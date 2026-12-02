"""Publish the StockFlow daily report or preview it without API access."""

import argparse
import json
import os
import sys
from datetime import date, datetime
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen
from zoneinfo import ZoneInfo

ZONE = ZoneInfo("Asia/Seoul")
END_DATE = date(2026, 12, 29)
OWNER, REPO = "heebaek200", "stockflow"
MAIN_REF = "refs/heads/main"
CATEGORY = "일일 리포트"
TEMPLATE = Path(__file__).resolve().parents[1] / "templates" / "daily-report.md"

REPOSITORY = """
query($owner: String!, $repo: String!) {
  repository(owner: $owner, name: $repo) {
    id
    discussionCategories(first:25) { nodes { id name } }
  }
}
"""
DISCUSSIONS = """
query($owner: String!, $repo: String!, $category: ID!, $after: String) {
  repository(owner: $owner, name: $repo) {
    discussions(first: 100, after: $after, categoryId: $category) {
      nodes { title url }
      pageInfo { hasNextPage endCursor }
    }
  }
}
"""
CREATE = """
mutation($repository: ID!, $category: ID!, $title: String!, $body: String!) {
  createDiscussion(input: {repositoryId: $repository, categoryId: $category,
                           title: $title, body: $body}) {
    discussion { url }
  }
}
"""


class ReportError(RuntimeError):
    """Represent a report operation failure safe to show in workflow logs."""


def posting_status(now):
    """Return the local report date and a skip reason when outside the window."""
    day = now.astimezone(ZONE).date()
    if day > END_DATE:
        return day, "after the posting end date"
    if day.weekday() >= 5:
        return day, "weekend"
    return day, None


def graphql(token, query, **variables):
    """Send one GraphQL request and surface transport and GraphQL failures."""
    request = Request(
        "https://api.github.com/graphql",
        data=json.dumps({"query": query, "variables": variables}).encode("utf-8"),
        headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urlopen(request, timeout=20) as response:
            result = json.load(response)
    except HTTPError as error:
        raise ReportError(f"GitHub GraphQL HTTP {error.code}") from None
    except (URLError, OSError, ValueError) as error:
        raise ReportError(f"GitHub GraphQL response failed ({type(error).__name__})") from None

    if not isinstance(result, dict):
        raise ReportError("Invalid GitHub GraphQL response")
    if result.get("errors"):
        messages = "; ".join(str(item.get("message", "unknown error")) for item in result["errors"])
        raise ReportError("GitHub GraphQL: " + messages.replace(token, "[redacted]"))
    if not isinstance(result.get("data"), dict):
        raise ReportError("GitHub GraphQL response has no data")
    return result["data"]


def find_report(api, category, title):
    """Return the post URL after checking the category's discussion pages."""
    cursor = None
    seen = set()
    # Older manually posted reports may have a literal Markdown heading prefix.
    titles = {title, f"# {title}"}
    while True:
        result = api(DISCUSSIONS, owner=OWNER, repo=REPO, category=category, after=cursor)
        page = (result.get("repository") or {}).get("discussions")
        if not page:
            raise ReportError("Discussion lookup returned no page")
        for discussion in page["nodes"]:
            if discussion["title"] in titles:
                if not discussion.get("url"):
                    raise ReportError("Existing daily report has no URL")
                return discussion["url"]
        page_info = page["pageInfo"]
        if not page_info["hasNextPage"]:
            return None
        cursor = page_info["endCursor"]
        if not cursor or cursor in seen:
            raise ReportError("Discussion pagination did not advance")
        seen.add(cursor)


def publish_report(api, title, body):
    """Publish once and reconcile an uncertain result with a fresh lookup."""
    repository = api(REPOSITORY, owner=OWNER, repo=REPO).get("repository")
    if not repository or not repository.get("id"):
        raise ReportError("StockFlow repository ID was not found")
    categories = [
        node["id"]
        for node in repository["discussionCategories"]["nodes"]
        if node["name"] == CATEGORY
    ]
    if len(categories) != 1:
        raise ReportError(f"Cannot resolve the {CATEGORY} category")
    category = categories[0]
    existing = find_report(api, category, title)
    if existing:
        return "Already exists", existing

    try:
        result = api(CREATE, repository=repository["id"], category=category, title=title, body=body)
        discussion = (result.get("createDiscussion") or {}).get("discussion") or {}
        if not discussion.get("url"):
            raise ReportError("Creation response has no discussion URL")
        return "Created", discussion["url"]
    except ReportError as creation_error:
        try:
            existing = find_report(api, category, title)
        except ReportError as lookup_error:
            raise ReportError(
                f"Creation not confirmed ({creation_error}); follow-up lookup failed ({lookup_error})"
            ) from None
        if existing:
            return "Found after an uncertain creation response", existing
        raise ReportError(f"Creation not confirmed ({creation_error}); no report found") from None


def run(now, publish, environ, api_factory=graphql):
    """Run with an injectable clock and API for offline testing."""
    day, reason = posting_status(now)
    title = f"일일 리포트 — {day.isoformat()}"
    if not publish:
        print(f"Date (KST): {day}\nEligible: {reason or 'yes'}\nTitle: {title}")
        print(TEMPLATE.read_text(encoding="utf-8"))
        return
    if reason:
        print(f"Skipped {day} (KST): {reason}")
        return
    if environ.get("GITHUB_REPOSITORY") != f"{OWNER}/{REPO}" or environ.get("GITHUB_REF") != MAIN_REF:
        raise ReportError("Publishing is restricted to heebaek200/stockflow on refs/heads/main")
    token = environ.get("GITHUB_TOKEN")
    if not token:
        raise ReportError("GITHUB_TOKEN is missing")
    body = TEMPLATE.read_text(encoding="utf-8")

    def api(query, **variables):
        return api_factory(token, query, **variables)

    status, url = publish_report(api, title, body)
    print(f"{status}: {url}")


def main():
    """Use the real clock and return a failing exit code for operation errors."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--publish", action="store_true", help="Publish instead of dry run")
    args = parser.parse_args()
    try:
        run(datetime.now(ZONE), args.publish, os.environ)
    except (ReportError, OSError, KeyError, TypeError, UnicodeError) as error:
        print(f"Daily report failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
