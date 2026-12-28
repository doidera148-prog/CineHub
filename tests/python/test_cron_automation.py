"""Regression tests for the scheduled build and cleanup automation."""

from __future__ import annotations

import sys
import unittest
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock

ROOT = Path(__file__).resolve().parents[2]
SCRIPT_DIR = ROOT / ".github" / "scripts"
sys.path.insert(0, str(SCRIPT_DIR))

import prune_actions_runs
import prune_release_tags


class CronWorkflowTests(unittest.TestCase):
    def test_all_scheduled_workflows_use_explicit_maceio_timezone_and_nonzero_minute(
        self,
    ):
        workflows = sorted((ROOT / ".github" / "workflows").glob("*.yml"))
        scheduled = []
        for path in workflows:
            content = path.read_text(encoding="utf-8")
            if "  schedule:" not in content:
                continue
            scheduled.append(path.name)
            section = content.split("  schedule:", 1)[1].split("\njobs:", 1)[0]
            self.assertIn('timezone: "America/Maceio"', section, path.name)
            for line in section.splitlines():
                if "- cron:" in line:
                    expression = line.split("cron:", 1)[1].strip().strip('"').strip("'")
                    fields = expression.split()
                    self.assertEqual(len(fields), 5, path.name)
                    self.assertNotEqual(fields[0], "0", path.name)
        self.assertEqual(
            scheduled,
            ["beta-after-merge.yml", "build.yml", "cleanup-actions.yml", "codeql.yml"],
            "Atualize esta lista quando um workflow ganhar ou perder schedule.",
        )

    def test_build_schedule_and_external_fallback_are_present(self):
        workflow = (ROOT / ".github" / "workflows" / "build.yml").read_text(
            encoding="utf-8"
        )
        self.assertIn('- cron: "37 3 * * *"', workflow)
        self.assertIn('timezone: "America/Maceio"', workflow)
        self.assertIn("repository_dispatch:", workflow)
        self.assertIn("types: [stable-watchdog]", workflow)
        self.assertIn("github.event_name == 'repository_dispatch'", workflow)

    def test_weekly_cleanup_schedule_is_monday_at_0223_maceio(self):
        workflow = (ROOT / ".github" / "workflows" / "cleanup-actions.yml").read_text(
            encoding="utf-8"
        )
        self.assertIn('- cron: "23 2 * * 1"', workflow)
        self.assertIn('timezone: "America/Maceio"', workflow)

    def test_release_cleanup_keeps_ten_per_channel_and_filters_exact_tag_prefixes(self):
        stable = [
            {"tagName": f"build-{index}", "isPrerelease": False} for index in range(12)
        ]
        beta = [
            {"tagName": f"beta-build-{index}", "isPrerelease": True}
            for index in range(12)
        ]
        interleaved = []
        for left, right in zip(stable, beta):
            interleaved.extend((left, right))
        interleaved.extend(
            [
                {
                    "tagName": "ffmpeg-ext-1.4.1",
                    "isPrerelease": True,
                },
                {
                    "tagName": "other-build-999",
                    "isPrerelease": False,
                },
            ]
        )

        self.assertEqual(
            prune_release_tags.obsolete_tags(interleaved, "stable"),
            ["build-10", "build-11"],
        )
        self.assertEqual(
            prune_release_tags.obsolete_tags(interleaved, "beta"),
            ["beta-build-10", "beta-build-11"],
        )

    def test_actions_cleanup_paginates_before_invoking_pruner_and_never_streams(
        self,
    ):
        workflow = (ROOT / ".github" / "workflows" / "cleanup-actions.yml").read_text(
            encoding="utf-8"
        )
        self.assertIn("--paginate --slurp", workflow)
        self.assertIn('> "$runs_file"', workflow)
        self.assertIn("python3 .github/scripts/prune_actions_runs.py", workflow)
        self.assertNotIn("< <(gh api", workflow)

    def test_release_cleanup_does_not_use_cleanup_tag_and_handles_absent_refs(self):
        workflow = (ROOT / ".github" / "workflows" / "build.yml").read_text(
            encoding="utf-8"
        )
        self.assertIn("python3 .github/scripts/prune_release_tags.py", workflow)
        expected_release_channel = (
            "RELEASE_CHANNEL: ${{ ((github.event_name == 'push' && github.ref == 'refs/heads/main') "
            "|| (github.event_name == 'workflow_dispatch' && inputs.publish_beta && github.ref == 'refs/heads/main')) "
            "&& 'beta' || 'stable' }}"
        )
        self.assertIn(expected_release_channel, workflow)
        self.assertIn('"$RELEASE_CHANNEL" > "$obsolete_tags"', workflow)
        self.assertIn(
            "steps.stable-gate.outputs.should_publish == 'true' && !(github.event_name == 'push'",
            workflow,
        )
        self.assertIn("'[updater-homologation]'", workflow)
        self.assertEqual(
            workflow.count("python3 .github/scripts/prune_release_tags.py"), 1
        )
        self.assertIn("git/ref/tags/$tag", workflow)
        self.assertIn("HTTP 404|Not Found", workflow)
        self.assertNotIn("--cleanup-tag", workflow)

    def test_release_pruning_rejects_invalid_channel_and_keep_count(self):
        with self.assertRaises(ValueError):
            prune_release_tags.obsolete_tags([], "nightly")
        with self.assertRaises(ValueError):
            prune_release_tags.obsolete_tags([], "stable", keep=-1)

    def test_actions_pruning_only_selects_expired_completed_runs_across_pages(self):
        now = datetime(2026, 11, 29, 12, 0, tzinfo=timezone.utc)
        payload = [
            {
                "workflow_runs": [
                    {
                        "id": 1,
                        "status": "completed",
                        "created_at": "2026-10-01T00:00:00Z",
                    },
                    {
                        "id": 2,
                        "status": "completed",
                        "created_at": "2026-11-01T00:00:00Z",
                    },
                    {
                        "id": 3,
                        "status": "in_progress",
                        "created_at": "2026-01-01T00:00:00Z",
                    },
                ]
            },
            {
                "workflow_runs": [
                    {
                        "id": 1,
                        "status": "completed",
                        "created_at": "2026-10-01T00:00:00Z",
                    },
                    {
                        "id": 4,
                        "status": "queued",
                        "created_at": "2026-01-01T00:00:00Z",
                    },
                ]
            },
        ]

        self.assertEqual(
            prune_actions_runs.expired_completed_run_ids(payload, 30, now),
            [1],
        )

    def test_actions_pruning_dry_run_never_calls_delete_api(self):
        payload = {
            "workflow_runs": [
                {"id": 10, "status": "completed", "created_at": "2026-01-01T00:00:00Z"}
            ]
        }
        runner = Mock()
        now = datetime(2026, 11, 29, 12, 0, tzinfo=timezone.utc)

        deleted = prune_actions_runs.prune_runs(
            payload,
            30,
            "doidera148-prog/CineHub",
            dry_run=True,
            now=now,
            runner=runner,
        )

        self.assertEqual(deleted, [])
        runner.assert_not_called()

    def test_actions_pruning_ignores_already_deleted_run_but_tracks_successful_deletes(
        self,
    ):
        payload = {
            "workflow_runs": [
                {"id": 10, "status": "completed", "created_at": "2026-01-01T00:00:00Z"},
                {"id": 11, "status": "completed", "created_at": "2026-01-02T00:00:00Z"},
            ]
        }
        now = datetime(2026, 11, 29, 12, 0, tzinfo=timezone.utc)
        responses = iter(
            [
                SimpleNamespace(returncode=0, stdout="", stderr=""),
                SimpleNamespace(returncode=1, stdout="", stderr="HTTP 404 Not Found"),
            ]
        )
        runner = Mock(side_effect=lambda *args, **kwargs: next(responses))

        deleted = prune_actions_runs.prune_runs(
            payload,
            30,
            "doidera148-prog/CineHub",
            now=now,
            runner=runner,
        )

        self.assertEqual(deleted, [10])
        self.assertEqual(runner.call_count, 2)

    def test_actions_pruning_stops_on_non_not_found_api_errors(self):
        payload = {
            "workflow_runs": [
                {"id": 10, "status": "completed", "created_at": "2026-01-01T00:00:00Z"}
            ]
        }
        now = datetime(2026, 11, 29, 12, 0, tzinfo=timezone.utc)
        runner = Mock(
            return_value=SimpleNamespace(
                returncode=1,
                stdout="",
                stderr="HTTP 403 Resource not accessible by integration",
            )
        )

        with self.assertRaisesRegex(RuntimeError, "HTTP 403"):
            prune_actions_runs.prune_runs(
                payload,
                30,
                "doidera148-prog/CineHub",
                now=now,
                runner=runner,
            )


if __name__ == "__main__":
    unittest.main()
