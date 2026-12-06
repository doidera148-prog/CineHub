"""Tests for the GitHub Actions run cleanup script."""

import importlib.util
import subprocess
import unittest
from datetime import datetime, timezone
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[2] / ".github/scripts/prune_actions_runs.py"
SPEC = importlib.util.spec_from_file_location("prune_actions_runs", SCRIPT)
pruner = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(pruner)

NOW = datetime(2026, 12, 6, tzinfo=timezone.utc)
OLD = "2026-10-01T00:00:00Z"
RECENT = "2026-12-01T00:00:00Z"


def run(run_id, status="completed", created_at=OLD):
    return {"id": run_id, "status": status, "created_at": created_at}


class CleanupSelectionTests(unittest.TestCase):
    def test_only_old_completed_runs_are_selected_and_duplicates_are_removed(self):
        payload = [
            {
                "workflow_runs": [
                    run(1),
                    run(2, "in_progress"),
                    run(3, created_at=RECENT),
                ]
            },
            {"workflow_runs": [run(1), run(4, "queued")]},
        ]
        self.assertEqual(pruner.expired_completed_run_ids(payload, 30, NOW), [1])

    def test_invalid_retention_and_naive_now_are_rejected(self):
        with self.assertRaises(ValueError):
            pruner.expired_completed_run_ids({}, 0, NOW)
        with self.assertRaises(ValueError):
            pruner.expired_completed_run_ids({}, 30, datetime(2026, 12, 6))


class CleanupDeleteTests(unittest.TestCase):
    def test_dry_run_never_calls_delete(self):
        def fail_if_called(*_args, **_kwargs):
            raise AssertionError("delete não deveria ser chamado")

        self.assertEqual(
            pruner.prune_runs(
                {"workflow_runs": [run(10)]},
                30,
                "owner/repo",
                dry_run=True,
                now=NOW,
                runner=fail_if_called,
            ),
            [],
        )

    def test_retries_rate_limit_and_then_succeeds(self):
        results = iter(
            [
                subprocess.CompletedProcess([], 1, "", "HTTP 429: rate limit"),
                subprocess.CompletedProcess([], 0, "HTTP/2 204 No Content", ""),
            ]
        )
        delays = []
        deleted = pruner.prune_runs(
            {"workflow_runs": [run(11)]},
            30,
            "owner/repo",
            now=NOW,
            runner=lambda *_args, **_kwargs: next(results),
            sleeper=delays.append,
            clock=lambda: 1_000.0,
        )
        self.assertEqual(deleted, [11])
        self.assertEqual(len(delays), 1)

    def test_retry_after_header_is_honored(self):
        result = subprocess.CompletedProcess(
            [], 1, "HTTP/2 429 Too Many Requests\nRetry-After: 7\n", ""
        )
        delays = []
        with self.assertRaises(RuntimeError):
            pruner.prune_runs(
                {"workflow_runs": [run(12)]},
                30,
                "owner/repo",
                now=NOW,
                runner=lambda *_args, **_kwargs: result,
                sleeper=delays.append,
                clock=lambda: 1_000.0,
            )
        self.assertEqual(delays, [7.0] * (pruner.MAX_DELETE_ATTEMPTS - 1))

    def test_secondary_rate_limit_403_is_retried(self):
        results = iter(
            [
                subprocess.CompletedProcess(
                    [], 1, "", "HTTP 403: secondary rate limit"
                ),
                subprocess.CompletedProcess([], 0, "", ""),
            ]
        )
        delays = []
        self.assertEqual(
            pruner.prune_runs(
                {"workflow_runs": [run(13)]},
                30,
                "owner/repo",
                now=NOW,
                runner=lambda *_args, **_kwargs: next(results),
                sleeper=delays.append,
                clock=lambda: 1_000.0,
            ),
            [13],
        )
        self.assertEqual(len(delays), 1)

    def test_missing_run_is_ignored(self):
        result = subprocess.CompletedProcess([], 1, "", "HTTP 404: Not Found")
        self.assertEqual(
            pruner.prune_runs(
                {"workflow_runs": [run(14)]},
                30,
                "owner/repo",
                now=NOW,
                runner=lambda *_args, **_kwargs: result,
                sleeper=lambda _delay: None,
            ),
            [],
        )

    def test_permanent_failure_does_not_prevent_later_deletions(self):
        results = iter(
            [
                subprocess.CompletedProcess(
                    [], 1, "", "HTTP 403: Resource not accessible"
                ),
                subprocess.CompletedProcess([], 0, "", ""),
            ]
        )
        with self.assertRaisesRegex(RuntimeError, "15: HTTP 403"):
            pruner.prune_runs(
                {"workflow_runs": [run(15), run(16)]},
                30,
                "owner/repo",
                now=NOW,
                runner=lambda *_args, **_kwargs: next(results),
                sleeper=lambda _delay: None,
            )

    def test_deletion_limit_defers_excess_runs(self):
        payload = {"workflow_runs": [run(17), run(18), run(19)]}
        calls = []
        self.assertEqual(
            pruner.prune_runs(
                payload,
                30,
                "owner/repo",
                now=NOW,
                runner=lambda *_args, **_kwargs: (
                    calls.append(True) or subprocess.CompletedProcess([], 0, "", "")
                ),
                sleeper=lambda _delay: None,
                max_deletions=2,
            ),
            [17, 18],
        )
        self.assertEqual(len(calls), 2)


if __name__ == "__main__":
    unittest.main()
