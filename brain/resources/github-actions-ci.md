---
title: "CI with GitHub Actions"
type: research
author: Taneesh-Bhojawala
created: "2026-11-08"
updated: "2026-11-08"
tags: [ci, github-actions, automation]
requirements: [SB-1, SB-3, TQ-5]
sources:
  - https://docs.github.com/en/actions/get-started/understand-github-actions
  - ".github/workflows/ci.yml"
  - https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows
  - https://docs.github.com/en/actions/tutorials/use-containerized-services/create-postgresql-service-containers
status: draft
---

# CI with GitHub Actions

**Summary:** GitHub Actions can run automated checks when something happens in a repository, such as a push or a pull request update. The guide explains how events start workflows and how workflows divide the work into jobs and steps.

## Key points

- A **workflow** is an automated process defined in a YAML file under `.github/workflows/`. Its `on` configuration selects the **events** that trigger it. A workflow can also run on a schedule or be started manually when configured for that.
- A **job** groups steps that run in order on the same runner. Steps can use files created by earlier steps in the job. Jobs normally run in parallel and can declare dependencies when one must finish before another starts.
- A **step** can execute a shell command with `run` or invoke a reusable **action** with `uses`. Checking out code is a common action. Running a validator is a common shell step.
- A **runner** is the machine that executes a job. GitHub provides hosted runners for Linux, Windows, and macOS. Teams can also operate their own runners.
- A **matrix** runs the same job with different inputs, such as several runtime versions. It is useful when those combinations represent versions or environments the team actually supports.

## Our repository CI workflow

- **Triggers.** `name: CI` is the workflow's display name. The `on` block enables the default pull request events (opened, synchronized with new commits, and reopened) and pushes to `main`. A feature-branch push can update an open PR and run CI through `pull_request`.
- **Permissions and overlapping runs.** The workflow grants its token read access to repository contents. The secret scan also requests read access to PR information. `concurrency.group` groups runs by Git ref, such as a PR's ref or the `main` branch ref. `cancel-in-progress: true` lets a newer run cancel an older run in the same group.
- **Jobs and steps.** The four jobs are independent and can run in parallel on separate `ubuntu-latest` runners. Each job checks out its own copy of the code. Within a job, steps run in order. `uses` calls a reusable action, `with` supplies action inputs, `run` executes a shell command, and `env` supplies environment variables.
- **Validate brain notes and skills (`validate-docs`).** After checkout, this job sets up Python 3.12 and installs the dependencies from `scripts/requirements.txt`. It checks skill metadata and brain citations (SB-3), checks note filenames, frontmatter, and wikilinks (SB-1), then runs pytest to check that the brain validator itself behaves correctly.
- **Lint (`lint`).** This job sets up Python, installs Ruff 0.6.9, and checks the Python code in `scripts` and `tests` for lint violations. The validator tests and the lint check serve different purposes. The tests exercise behavior and Ruff checks code statically.
- **Secret scanning (`secret-scan`).** Checkout uses `fetch-depth: 0` to fetch the full Git history. The Gitleaks action uses GitHub's workflow token through an environment variable and checks for patterns associated with exposed credentials.
- **Build and test (`build-and-test`).** This job runs checkout and an `echo` command. A green result here means the placeholder ran successfully. Ledger application compilation, application tests, and test database setup are pending.

## When push and pull request checks run

- Under `push`, `branches` filters the branch receiving the push. Under `pull_request`, it filters the PR's target branch. The default PR activity types are `opened`, `synchronize` (the source branch is updated), and `reopened`.
- For an open, mergeable PR, the default checkout tests GitHub's proposed merge of the source and target branches. A push run checks out the commit at the tip of the branch that was pushed.

| Scenario in our current workflow | What triggers CI |
| --- | --- |
| Push to a feature branch before opening a PR | Neither trigger matches. |
| Open a PR or push another commit to its source branch | `pull_request` runs for the PR activity. |
| Merge the PR into `main` | `push` runs because `main` changed. |

## PostgreSQL as a CI service

- A job on an Ubuntu runner can declare `services.postgres` to start a PostgreSQL container alongside its steps. GitHub creates a fresh service container for the job and removes it when the job ends. [Service container lifecycle](https://docs.github.com/en/actions/tutorials/use-containerized-services/use-docker-service-containers#communicating-with-docker-service-containers)
- The example uses `pg_isready` as a health check. This checks whether PostgreSQL accepts connections. The job still needs to configure its client and apply the application schema.
- When test steps run directly on the runner, the example maps port `5432` from the container to the runner and connects through `localhost:5432`. When the job itself runs in a container, it can use the service label `postgres` as the hostname over the shared Docker network.
- The guide's Node.js demo creates a sample table and writes and reads data. It shows how to verify the connection and basic database operations.

## How it applies to our project

The existing checks provide feedback on repository tooling and documentation. The application build and tests are a separate part of the SDLC's PR checks. To assess TQ-5, inspect both the events that trigger the workflow and the steps that run the application tests. Currently, the direct push trigger covers `main` only, and the application job provisions no isolated test database.

The planned application tests can run under these same two event types. Meeting TQ-5 also requires deciding how to cover feature-branch pushes before a PR exists. If the push filter is widened, a push to a branch with an open PR can start both a push run and a PR run.

**Candidate setup for TQ-5.** If PostgreSQL is used, the application test job can start a fresh service container, connect using test-only settings, apply the ledger schema, and run integration tests against it. A fresh database per job isolates CI runs from each other. Tests that share the database within one job still need to manage their own test data.

## Open questions

- Which push and pull request triggers should run application tests to satisfy TQ-5 while avoiding duplicate runs where possible?
- How will the application test job start and initialize its isolated database once the team has decided on the stack?

## Sources

- [GitHub Docs — Understanding GitHub Actions](https://docs.github.com/en/actions/get-started/understand-github-actions)

- [Repository CI workflow](../../.github/workflows/ci.yml)
- [GitHub Docs — Events that trigger workflows](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows)
- [GitHub Docs — Creating PostgreSQL service containers](https://docs.github.com/en/actions/tutorials/use-containerized-services/create-postgresql-service-containers)

## Links

- [[sdlc-workflow-requirements]] for the CI deliverables and PR checks.
- [[financial-ledger-project-requirements]] for the isolated test database requirement (TQ-5).
- Cited by [ADR-001](../../docs/adr/ADR-001-technology-stack.md)
