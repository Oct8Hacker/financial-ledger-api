"""Validate every skills/<name>/SKILL.md against the Agent Skills spec (agentskills.io).

Checks:
  - each skill folder contains a SKILL.md
  - valid YAML frontmatter with only known fields
  - name: 1-64 chars, lowercase letters/digits/hyphens, no leading/trailing or double hyphen,
    and identical to the folder name
  - description: non-empty, at most 1024 chars
  - compatibility (optional): at most 500 chars
  - the skill cites at least one existing brain note via [[wikilink]] (SB-3), and none are broken

Exit code 1 if any error is found.
"""

import re
import sys

from brainlib import SKILLS, brain_notes, read_frontmatter, rel, wikilinks

KNOWN_FIELDS = {"name", "description", "license", "compatibility", "metadata", "allowed-tools"}
NAME_RE = re.compile(r"[a-z0-9]+(-[a-z0-9]+)*")


def main():
    note_names = {p.stem for p in brain_notes()}
    skill_dirs = sorted(p for p in SKILLS.iterdir() if p.is_dir()) if SKILLS.exists() else []
    errors = []

    for folder in skill_dirs:
        skill_file = folder / "SKILL.md"
        if not skill_file.exists():
            errors.append(f"{rel(folder)}: missing SKILL.md")
            continue
        where = rel(skill_file)

        try:
            meta, body = read_frontmatter(skill_file)
        except ValueError as exc:
            errors.append(f"{where}: {exc}")
            continue

        for field in sorted(set(meta) - KNOWN_FIELDS):
            errors.append(f"{where}: unknown frontmatter field '{field}'")

        name = meta.get("name")
        if not isinstance(name, str) or not name:
            errors.append(f"{where}: 'name' is required")
        else:
            if len(name) > 64 or not NAME_RE.fullmatch(name):
                errors.append(f"{where}: name '{name}' must be 1-64 lowercase letters, digits and single hyphens")
            if name != folder.name:
                errors.append(f"{where}: name '{name}' must match folder name '{folder.name}'")

        description = meta.get("description")
        if not isinstance(description, str) or not description.strip():
            errors.append(f"{where}: 'description' is required")
        elif len(description) > 1024:
            errors.append(f"{where}: description is {len(description)} chars (max 1024)")

        compatibility = meta.get("compatibility")
        if compatibility is not None and len(str(compatibility)) > 500:
            errors.append(f"{where}: compatibility is longer than 500 chars")

        if "metadata" in meta and not isinstance(meta["metadata"], dict):
            errors.append(f"{where}: 'metadata' must be a mapping")

        cited = wikilinks(body)
        for target in sorted(cited - note_names):
            errors.append(f"{where}: cites [[{target}]], which is not a brain note")
        if not cited & note_names:
            errors.append(f"{where}: must cite at least one brain note with [[wikilink]] (SB-3)")

    for message in errors:
        print(f"ERROR    {message}")
    print(f"\nChecked {len(skill_dirs)} skills: {len(errors)} error(s).")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
