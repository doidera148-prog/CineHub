#!/usr/bin/env python3
"""Prune completed GitHub Actions runs older than the configured retention period."""

from __future__ import annotations

import argparse
import json
import os
import random
import re
import subprocess
import time
from datetime import datetime, timedelta, timezone
from email.utils import parsedate_to_datetime
from pathlib import Path
from typing import Any, Callable

MAX_DELETIONS_PER_RUN = 200
MAX_DELETE_ATTEMPTS = 5
RETRYABLE_STATUSES = {429, 500, 502, 503, 504}


def _parse_timestamp(value: str) -> datetime:
    parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
    if parsed.tzinfo is None:
        raise ValueError(f"Timestamp sem fuso horário: {value}")
    return parsed.astimezone(timezone.utc)


def flatten_workflow_runs(payload: Any) -> list[dict[str, Any]]:
    pages = payload if isinstance(payload, list) else [payload]
    runs: dict[int, dict[str, Any]] = {}
    for page in pages:
        if not isinstance(page, dict):
            raise ValueError("Cada página da API precisa ser um objeto JSON.")
        page_runs = page.get("workflow_runs", [])
        if not isinstance(page_runs, list):
            raise ValueError("workflow_runs precisa ser uma lista.")
        for run in page_runs:
            if not isinstance(run, dict) or not isinstance(run.get("id"), int):
                continue
            runs[run["id"]] = run
    return list(runs.values())


def expired_completed_run_ids(
    payload: Any,
    retention_days: int,
    now: datetime | None = None,
) -> list[int]:
    if not 1 <= retention_days <= 365:
        raise ValueError("retention_days deve estar entre 1 e 365.")
    current = now or datetime.now(timezone.utc)
    if current.tzinfo is None:
        raise ValueError("now precisa conter fuso horário.")
    cutoff = current.astimezone(timezone.utc) - timedelta(days=retention_days)

    expired: list[tuple[datetime, int]] = []
    for run in flatten_workflow_runs(payload):
        if run.get("status") != "completed":
            continue
        created_at = run.get("created_at")
        if not isinstance(created_at, str):
            raise ValueError(f"Execução {run['id']} sem created_at válido.")
        created = _parse_timestamp(created_at)
        if created < cutoff:
            expired.append((created, run["id"]))
    expired.sort()
    return [run_id for _, run_id in expired]


def _response_status(output: str) -> int | None:
    matches = re.findall(r"HTTP(?:/\d(?:\.\d)?)?\s+(\d{3})", output, re.IGNORECASE)
    return int(matches[-1]) if matches else None


def _retry_delay(output: str, attempt: int, now: float) -> float:
    retry_after = re.search(r"(?im)^retry-after:\s*(\S+)\s*$", output)
    if retry_after:
        value = retry_after.group(1)
        try:
            return max(0.0, min(300.0, float(value)))
        except ValueError:
            try:
                retry_at = parsedate_to_datetime(value)
                return max(0.0, min(300.0, retry_at.timestamp() - now))
            except (TypeError, ValueError, OverflowError):
                pass

    reset = re.search(r"(?im)^x-ratelimit-reset:\s*(\d+)\s*$", output)
    if reset:
        return max(1.0, min(300.0, float(reset.group(1)) - now))

    return min(60.0, 2.0 ** (attempt - 1)) + random.uniform(0.0, 0.5)


def _is_retryable(status: int | None, output: str) -> bool:
    if status in RETRYABLE_STATUSES:
        return True
    return status == 403 and bool(
        re.search(r"rate.?limit|secondary rate", output, re.IGNORECASE)
    )


def _delete_run(
    run_id: int,
    repository: str,
    runner: Callable[..., Any],
    sleeper: Callable[[float], None],
    clock: Callable[[], float],
) -> str:
    command = [
        "gh",
        "api",
        "--include",
        "--method",
        "DELETE",
        f"repos/{repository}/actions/runs/{run_id}",
    ]
    for attempt in range(1, MAX_DELETE_ATTEMPTS + 1):
        result = runner(
            command,
            capture_output=True,
            text=True,
            check=False,
        )
        output = (result.stdout or "") + "\n" + (result.stderr or "")
        if result.returncode == 0:
            return "deleted"

        status = _response_status(output)
        if status in {404, 410}:
            return "already_gone"
        if not _is_retryable(status, output) or attempt == MAX_DELETE_ATTEMPTS:
            raise RuntimeError(
                f"HTTP {status or 'desconhecido'}: {output.strip() or 'erro sem detalhes'}"
            )

        delay = _retry_delay(output, attempt, clock())
        print(
            f"Falha temporária ao remover execução {run_id} "
            f"(HTTP {status}); tentativa {attempt}/{MAX_DELETE_ATTEMPTS}. "
            f"Nova tentativa em {delay:.1f}s."
        )
        sleeper(delay)

    raise AssertionError("loop de retry terminou inesperadamente")


def prune_runs(
    payload: Any,
    retention_days: int,
    repository: str,
    dry_run: bool = False,
    now: datetime | None = None,
    runner: Callable[..., Any] = subprocess.run,
    sleeper: Callable[[float], None] = time.sleep,
    clock: Callable[[], float] = time.time,
    max_deletions: int = MAX_DELETIONS_PER_RUN,
) -> list[int]:
    if max_deletions < 1:
        raise ValueError("max_deletions precisa ser maior que zero.")

    eligible_ids = expired_completed_run_ids(payload, retention_days, now)
    run_ids = eligible_ids[:max_deletions]
    deferred = len(eligible_ids) - len(run_ids)
    deleted: list[int] = []
    already_gone = 0
    failures: list[str] = []

    print(
        f"Elegíveis: {len(eligible_ids)}; limite desta execução: "
        f"{max_deletions}; adiadas: {deferred}; simulação: {dry_run}."
    )

    for run_id in run_ids:
        print(f"Execução antiga: id={run_id}")
        if dry_run:
            continue
        try:
            outcome = _delete_run(run_id, repository, runner, sleeper, clock)
            if outcome == "deleted":
                deleted.append(run_id)
                print(f"Removida: {run_id}")
            else:
                already_gone += 1
                print(f"Execução {run_id} já removida; ignorando.")
        except RuntimeError as error:
            failures.append(f"{run_id}: {error}")
            print(f"::warning::Falha ao remover execução {run_id}: {error}")

    print(
        f"Resumo: removidas={len(deleted)}, já ausentes={already_gone}, "
        f"falhas={len(failures)}, adiadas_por_limite={deferred}, "
        f"elegíveis={len(eligible_ids)}."
    )
    if dry_run:
        print("Simulação concluída; nada foi apagado.")
    if failures:
        raise RuntimeError(
            "A limpeza terminou com falhas após tentar todas as execuções: "
            + "; ".join(failures)
        )
    return deleted


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--runs-json", required=True, type=Path)
    parser.add_argument("--retention-days", required=True, type=int)
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    repository = os.environ.get("GITHUB_REPOSITORY")
    if not repository:
        raise SystemExit("GITHUB_REPOSITORY não está definido.")

    payload = json.loads(args.runs_json.read_text(encoding="utf-8"))
    prune_runs(
        payload,
        args.retention_days,
        repository,
        dry_run=args.dry_run,
    )


if __name__ == "__main__":
    main()
