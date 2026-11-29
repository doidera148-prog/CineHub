#!/usr/bin/env python3
"""Prune completed GitHub Actions runs older than the configured retention period."""

from __future__ import annotations

import argparse
import json
import os
import subprocess
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Callable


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


def prune_runs(
    payload: Any,
    retention_days: int,
    repository: str,
    dry_run: bool = False,
    now: datetime | None = None,
    runner: Callable[..., Any] = subprocess.run,
) -> list[int]:
    run_ids = expired_completed_run_ids(payload, retention_days, now)
    deleted: list[int] = []

    for run_id in run_ids:
        print(f"Execução antiga: id={run_id}")
        if dry_run:
            continue
        result = runner(
            [
                "gh",
                "api",
                "--silent",
                "--method",
                "DELETE",
                f"repos/{repository}/actions/runs/{run_id}",
            ],
            capture_output=True,
            text=True,
            check=False,
        )
        if result.returncode != 0:
            error = (result.stderr or "") + (result.stdout or "")
            if "HTTP 404" in error or "HTTP 410" in error:
                print(f"Execução {run_id} já removida; ignorando.")
                continue
            raise RuntimeError(f"Falha ao remover execução {run_id}: {error.strip()}")
        deleted.append(run_id)
        print(f"Removida: {run_id}")

    print(f"Total de execuções elegíveis: {len(run_ids)}")
    if dry_run:
        print("Simulação concluída; nada foi apagado.")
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
