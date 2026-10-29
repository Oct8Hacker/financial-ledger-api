"""Validate brain notes against the schema in AGENTS.md section 4.2.

Checks every note in brain/ (except templates/):
  - kebab-case filename
  - valid YAML frontmatter with all required fields and allowed values
  - every [[wikilink]] points to an existing note
  - every note except index and log links to at least one other note (SB-1)

Exit code 1 if any error is found. Warnings (e.g. author still TBD) don't fail the build.
"""

import datetime as dt
import re
import sys

from brainlib import brain_notes, read_frontmatter, rel, wikilinks

REQUIRED = ["title", "type", "author", "created", "updated", "tags", "requirements", "sources", "status"]
TYPES = {"research", "resource", "project", "area", "ai-session", "stage-review", "meeting", "meta"}
STATUSES = {"draft", "reviewed"}
LIST_FIELDS = ["tags", "requirements", "sources"]
NO_LINK_REQUIRED = {"index", "log"}
KEBAB_RE = re.compile(r"[a-z0-9]+(-[a-z0-9]+)*")


def is_date(value):
    if isinstance(value, dt.date):
        return True
    if not isinstance(value, str) or not re.fullmatch(r"\d{4}-\d{2}-\d{2}", value):
        return False
    try:
        dt.date.fromisoformat(value)
    except ValueError:
        return False
    return True


def main():
    notes = brain_notes()
    names = {p.stem for p in notes}
    errors, warnings = [], []

    for path in notes:
        where = rel(path)
        if not KEBAB_RE.fullmatch(path.stem):
            errors.append(f"{where}: filename must be kebab-case (e.g. acid-transactions.md)")

        try:
            meta, body = read_frontmatter(path)
        except ValueError as exc:
            errors.append(f"{where}: {exc}")
            continue

        for field in REQUIRED:
            if field not in meta:
                errors.append(f"{where}: missing frontmatter field '{field}'")
        if meta.get("type") not in TYPES:
            errors.append(f"{where}: type '{meta.get('type')}' is not one of {sorted(TYPES)}")
        if meta.get("status") not in STATUSES:
            errors.append(f"{where}: status '{meta.get('status')}' is not one of {sorted(STATUSES)}")
        for field in ("created", "updated"):
            if field in meta and not is_date(meta[field]):
                errors.append(f"{where}: '{field}' must be a real date in YYYY-MM-DD format")
        for field in LIST_FIELDS:
            if field in meta and not isinstance(meta[field], list):
                errors.append(f"{where}: '{field}' must be a list, e.g. {field}: []")
        if not str(meta.get("title") or "").strip():
            errors.append(f"{where}: 'title' must not be empty")

        author = str(meta.get("author") or "").strip()
        if not author:
            errors.append(f"{where}: 'author' must not be empty")
        elif author.upper() == "TBD":
            warnings.append(f"{where}: author is still TBD")

        links = wikilinks(body)
        for target in sorted(links - names):
            errors.append(f"{where}: broken link [[{target}]]")
        if path.stem not in NO_LINK_REQUIRED and not links - {path.stem}:
            errors.append(f"{where}: note has no [[wikilinks]] to another note (SB-1 requires at least one)")

    for message in warnings:
        print(f"WARNING  {message}")
    for message in errors:
        print(f"ERROR    {message}")
    print(f"\nChecked {len(notes)} notes: {len(errors)} error(s), {len(warnings)} warning(s).")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
