"""Regression tests for scripts/validate_brain.py (TQ-8: every defect gets a regression test)."""

import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "scripts"))

import brainlib  # noqa: E402
import validate_brain  # noqa: E402

NOTE = """---
title: Test note
type: research
author: Oct8Hacker
created: {created}
updated: 2026-10-29
tags: []
requirements: []
sources: []
status: draft
---
{body}
"""


@pytest.fixture
def vault(tmp_path, monkeypatch):
    """An empty vault in a temp folder, with an index note other notes can link to."""
    brain = tmp_path / "brain"
    (brain / "inbox").mkdir(parents=True)
    monkeypatch.setattr(brainlib, "ROOT", tmp_path)
    monkeypatch.setattr(brainlib, "BRAIN", brain)
    (brain / "index.md").write_text(NOTE.format(created="2026-10-29", body="Index"), encoding="utf-8")
    return brain


def add_note(vault, name, body="See [[index]].", created="2026-10-29"):
    (vault / "inbox" / f"{name}.md").write_text(NOTE.format(created=created, body=body), encoding="utf-8")


def test_note_linking_to_another_note_passes(vault):
    add_note(vault, "good-note")
    assert validate_brain.main() == 0


def test_note_with_only_a_self_link_fails(vault, capsys):
    # Regression: a self-link used to satisfy the SB-1 "link to another note" rule.
    add_note(vault, "review-probe", body="[[review-probe]]")
    assert validate_brain.main() == 1
    assert "no [[wikilinks]] to another note" in capsys.readouterr().out


def test_self_link_plus_real_link_passes(vault):
    add_note(vault, "mixed-links", body="[[mixed-links]] and [[index]]")
    assert validate_brain.main() == 0


@pytest.mark.parametrize("created", ["2026-10-29", '"2026-10-29"', '"2024-02-29"'])
def test_real_dates_pass(vault, created):
    add_note(vault, "dated-note", created=created)
    assert validate_brain.main() == 0


@pytest.mark.parametrize("created", ['"2026-99-99"', '"2026-02-30"', '"2025-02-29"', '"2026-1-5"', '"yesterday"'])
def test_impossible_or_malformed_dates_fail(vault, created, capsys):
    # Regression: quoted impossible dates such as "2026-99-99" used to pass the format check.
    add_note(vault, "dated-note", created=created)
    assert validate_brain.main() == 1
    assert "'created' must be a real date" in capsys.readouterr().out
