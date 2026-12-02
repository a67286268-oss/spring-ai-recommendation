"""Verify the daily report workflow logic without publishing to GitHub."""

import importlib.util
import io
import json
import unittest
from contextlib import redirect_stdout
from datetime import datetime, timezone
from pathlib import Path
from unittest.mock import Mock, patch

SPEC = importlib.util.spec_from_file_location(
    "daily_report", Path(__file__).with_name("create-daily-report.py")
)
report = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(report)

TITLE = "일일 리포트 — 2026-12-01"
URL = "https://example.test/discussions/12"
REPOSITORY = {"repository": {"id": "R", "discussionCategories": {
    "nodes": [{"id": "C", "name": "일일 리포트"}]
}}}


def page(nodes=(), cursor=None):
    """Build a response for one page of discussions."""
    return {"repository": {"discussions": {
        "nodes": list(nodes), "pageInfo": {"hasNextPage": bool(cursor), "endCursor": cursor}
    }}}


class DailyReportTest(unittest.TestCase):
    def test_kst_schedule(self):
        for day, eligible in (
            ("2026-12-01", True), ("2026-12-05", False), ("2026-12-06", False),
            ("2026-12-25", True), ("2026-12-29", True), ("2026-12-30", False),
            ("2027-01-01", False),
        ):
            with self.subTest(day=day):
                local_day, reason = report.posting_status(datetime.fromisoformat(day + "T08:00+00:00"))
                self.assertEqual(local_day.isoformat(), day)
                self.assertEqual(reason is None, eligible)
        day, reason = report.posting_status(datetime(2026, 12, 29, 15, tzinfo=timezone.utc))
        self.assertEqual(day.isoformat(), "2026-12-30")
        self.assertIsNotNone(reason)

    def test_dry_run_uses_no_api_and_renders_title_and_body(self):
        api = Mock()
        output = io.StringIO()
        with redirect_stdout(output):
            report.run(datetime.fromisoformat("2026-12-01T00:00+09:00"), False, {}, api)
        api.assert_not_called()
        self.assertIn(f"Title: {TITLE}", output.getvalue())
        self.assertIn("### 오늘 한 일", output.getvalue())

    def test_manual_publish_after_end_skips_before_api(self):
        api = Mock()
        with redirect_stdout(io.StringIO()):
            report.run(datetime.fromisoformat("2026-12-30T09:00+09:00"), True, {}, api)
        api.assert_not_called()

    def test_other_ref_cannot_publish(self):
        api = Mock()
        with self.assertRaisesRegex(report.ReportError, "restricted"):
            report.run(datetime.fromisoformat("2026-12-01T09:00+09:00"), True,
                       {"GITHUB_REPOSITORY": "heebaek200/stockflow",
                        "GITHUB_REF": "refs/heads/feature"}, api)
        api.assert_not_called()

    def test_manual_publish_before_17_kst(self):
        api = Mock(side_effect=[REPOSITORY, page(), {"createDiscussion": {"discussion": {"url": URL}}}])
        with redirect_stdout(io.StringIO()):
            report.run(datetime.fromisoformat("2026-12-01T09:00+09:00"), True,
                       {"GITHUB_REPOSITORY": "heebaek200/stockflow", "GITHUB_REF": report.MAIN_REF,
                        "GITHUB_TOKEN": "test-token"}, api)
        self.assertEqual(api.call_args.kwargs["title"], TITLE)
        self.assertEqual(api.call_args.args[1], report.CREATE)

    def test_second_page_legacy_title_prevents_duplicate(self):
        for title in (TITLE, f"# {TITLE}"):
            with self.subTest(title=title):
                api = Mock(side_effect=[REPOSITORY, page(cursor="next"), page([{"title": title, "url": URL}])])
                self.assertEqual(report.publish_report(api, TITLE, "body"), ("Already exists", URL))
                self.assertEqual(api.call_count, 3)
                self.assertEqual(api.call_args.kwargs["after"], "next")

    def test_missing_category_fails_before_publishing(self):
        api = Mock(return_value={"repository": {"id": "R", "discussionCategories": {"nodes": []}}})
        with self.assertRaisesRegex(report.ReportError, "Cannot resolve"):
            report.publish_report(api, TITLE, "body")
        api.assert_called_once()

    def test_lookup_failure_prevents_create(self):
        api = Mock(side_effect=[REPOSITORY, page(cursor="next"), report.ReportError("lookup failed")])
        with self.assertRaisesRegex(report.ReportError, "lookup failed"):
            report.publish_report(api, TITLE, "body")
        self.assertTrue(all(call.args[0] != report.CREATE for call in api.call_args_list))

    def test_uncertain_create_reconciles_once_without_retrying_mutation(self):
        for found in (True, False):
            with self.subTest(found=found):
                matches = [{"title": TITLE, "url": URL}] if found else []
                api = Mock(side_effect=[REPOSITORY, page(), report.ReportError("timeout"), page(matches)])
                if found:
                    self.assertEqual(report.publish_report(api, TITLE, "body")[1], URL)
                else:
                    with self.assertRaisesRegex(report.ReportError, "no report found"):
                        report.publish_report(api, TITLE, "body")
                self.assertEqual(sum(call.args[0] == report.CREATE for call in api.call_args_list), 1)

    def test_graphql_errors_fail_even_with_data_and_redact_token(self):
        response = io.BytesIO(json.dumps({
            "data": {"repository": None}, "errors": [{"message": "denied test-token"}],
        }).encode())
        with patch.object(report, "urlopen", return_value=response):
            with self.assertRaisesRegex(report.ReportError, r"denied \[redacted\]"):
                report.graphql("test-token", report.REPOSITORY)
