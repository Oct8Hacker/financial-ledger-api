"""Shared helpers for the brain and skill validators."""

import re
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parent.parent
BRAIN = ROOT / "brain"
SKILLS = ROOT / "skills"

FRONTMATTER_RE = re.compile(r"\A---\r?\n(.*?)\r?\n---\r?\n", re.S)
FENCED_CODE_RE = re.compile(r"^```.*?^```", re.S | re.M)
INLINE_CODE_RE = re.compile(r"`[^`\n]*`")
WIKILINK_RE = re.compile(r"\[\[([^\]|#]+)(?:[#|][^\]]*)?\]\]")


def read_frontmatter(path):
    """Return (frontmatter dict, body text). Raises ValueError if missing or invalid."""
    text = path.read_text(encoding="utf-8")
    match = FRONTMATTER_RE.match(text)
    if not match:
        raise ValueError("missing YAML frontmatter (file must start with '---')")
    try:
        data = yaml.safe_load(match.group(1))
    except yaml.YAMLError as exc:
        raise ValueError(f"invalid YAML frontmatter: {exc}") from exc
    if not isinstance(data, dict):
        raise ValueError("frontmatter must be a YAML mapping")
    return data, text[match.end():]


def wikilinks(text):
    """Wikilink targets in text, ignoring anything inside code blocks or inline code."""
    text = FENCED_CODE_RE.sub("", text)
    text = INLINE_CODE_RE.sub("", text)
    return {target.strip() for target in WIKILINK_RE.findall(text)}


def brain_notes():
    """All vault notes, excluding templates and Obsidian config."""
    return sorted(
        p for p in BRAIN.rglob("*.md")
        if "templates" not in p.relative_to(BRAIN).parts
        and ".obsidian" not in p.parts
    )


def rel(path):
    return path.relative_to(ROOT).as_posix()
