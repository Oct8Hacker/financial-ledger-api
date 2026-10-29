---
title: Second Brain – Learning Path
type: resource
author: Oct8Hacker
created: 2026-10-29
updated: 2026-10-29
tags: [second-brain, para, obsidian, agent-skills, learning]
requirements: [SB-1, SB-4, SB-6]
sources: [https://fortelabs.com/blog/para, https://agentskills.io/specification]
status: draft
---

# Second Brain – Learning Path

> Learning path for the team before we set up the `brain/` vault for the Financial Ledger project.
> **Time:** Steps 1, 2, 3 and 5 are for **every member** (about 3 hours in total). Step 4 (Agent Skills, ~30 min) is mainly for whoever builds the skills (P4), though everyone should skim it.

---

## Step 1: The concept (~45 min)

*What a second brain is, and why PARA sorts notes the way it does.*

- 📖 **Tiago Forte – "The PARA Method"**: <https://fortelabs.com/blog/para>
  The original article from the person who coined the term. The best single read on why there are four folders.
- 📖 **Anytype docs – "PARA Method for note-taking"**: <https://doc.anytype.io/anytype-docs/use-cases/para-method-for-note-taking>
  A short, practical summary if the original feels long.
- 🎧 *Optional:* **Asian Efficiency podcast with Tiago Forte (Ep. 586)**: <https://www.asianefficiency.com/podcasts/586-build-a-second-brain-tiago-forte/>
  Good for a commute. It covers the **CODE** workflow (Capture → Organize → Distill → Express), which maps onto our `brain-ingest` / `brain-refine` / `brain-query` skills.

---

## Step 2: The tool, Obsidian (~1 hour)

*How to create notes, link them with `[[wikilinks]]`, and use graph view.*

- 🎥 **Linking Your Thinking – "Obsidian for Beginners: Start HERE"**: <https://www.youtube.com/watch?v=QgbLb6QCK88>
  The most recommended beginner series. It covers setup, linking, backlinks and graph view. Watch it on the original channel, because some sites that mirror it are spam.
- 🎥 **Kevin Stratvert – "How to Use Obsidian (Beginner Tutorial)"**: <https://kevinstratvert.com/2026/07/29/how-to-use-obsidian-beginner-tutorial/>
  A broader overview that also covers Markdown, search, plugins and sync.
- 📖 **Obsidian Help – "Link notes"**: <https://obsidian.md/help/Getting%2Bstarted/Link%2Bnotes>
  The official docs. Keep it open as a reference.

---

## Step 3: AI + second brain, the professor's twist (~1 hour)

*How an AI agent reads and maintains the vault. This is the "brain skills" part of the project.*

- 📖 **Karpathy's "LLM Wiki" idea**
  - Guide: <https://blog.starmorph.com/blog/karpathy-llm-wiki-knowledge-base-guide>
  - News coverage: <https://venturebeat.com/data/karpathy-shares-llm-knowledge-base-architecture-that-bypasses-rag-with-an>

  The closest match to our project's design: raw sources come in → the AI writes linked wiki pages → a schema file sets the rules. Its three operations (ingest, query, lint) correspond to our `brain-ingest`, `brain-query` and `brain-refine`.
- 📖 **"How to build a second brain with Obsidian and Claude Code (step by step)"**: <https://codemeetai.substack.com/p/how-to-build-a-second-brain-with>
  A practical walkthrough with a folder structure and a root instruction file. For us, that file is `AGENTS.md`.
- 📖 **Cyril Simonnet – "I built a second brain with Claude"**: <https://cyrilsimonnet.substack.com/p/i-built-a-second-brain-with-claude>
  Practical tip: keep the root instruction file short.
- 🎥 *Optional* (video summary pages):
  - Claude Code + Obsidian as a second brain: <https://videohighlight.com/v/2kbINqpluM0>
  - Second brain with Claude Code + Obsidian + Skills: <https://videohighlight.com/v/jYMhDEzNAN0>

> ⚠️ **About the professor's reference:** the SDLC PDF cites *"How I Built My Second Brain with Obsidian + Claude Code"* but gives no link. The closest match found is <https://medium.com/@kevin.tsyen/how-i-built-my-second-brain-with-obsidian-54edad2ecc44>, but it isn't confirmed to be the same article.
> **Action:** ask the professor for the exact link, since our brain skills are supposed to be based on it.

---

## Step 4: Agent Skills, the `SKILL.md` format (~30 min, mainly P4)

*How to write `brain-ingest`, `brain-refine`, `brain-query`, `local-check` and `simulate-transfer`. CI must also validate these files.*

- 📖 **Official specification**: <https://agentskills.io/specification>
  This is what our CI validates against. Key rules:
  - Each skill is a **folder** containing a `SKILL.md` file: YAML frontmatter followed by Markdown instructions.
  - `name`: required, at most 64 characters, lowercase letters, numbers and hyphens only, cannot start or end with `-` or contain `--`, and **must match the folder name**.
  - `description`: required, at most 1024 characters, and says what the skill does **and when to use it**.
  - Optional: `license`, `compatibility`, `metadata`, plus `scripts/`, `references/` and `assets/` folders.
- 💻 **Anthropic's example skills**: <https://github.com/anthropics/skills>
  Real `SKILL.md` files to copy the style from.

---

## Step 5: 20-minute practice (everyone, before we build the real vault)

On your own laptop:

1. Install Obsidian (<https://obsidian.md>) and create a **test vault**.
2. Create the folders `inbox/`, `projects/`, `areas/`, `resources/` and `archive/`.
3. Write **two notes** on a topic from your track (e.g. "Idempotency keys" and "ACID transactions") and link them with `[[...]]`.
4. Open **graph view** and see the two notes connected.

Once everyone has done this, the real vault structure will feel familiar instead of confusing.

---

## Checklist

| Member | Step 1 | Step 2 | Step 3 | Step 4 | Practice |
|---|:-:|:-:|:-:|:-:|:-:|
| P1 | ☐ | ☐ | ☐ | – | ☐ |
| P2 | ☐ | ☐ | ☐ | – | ☐ |
| P3 | ☐ | ☐ | ☐ | – | ☐ |
| P4 | ☐ | ☐ | ☐ | ☐ | ☐ |

---

## Links
- Used for: [[stage-1-requirements]]
- Vault entry point: [[index]]
