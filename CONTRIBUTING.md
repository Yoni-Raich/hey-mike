# Contributing

Thanks for helping with Hey Mike. It is a Developer Preview, so clear
evidence and small changes matter more than broad claims.

## Development workflow

Start by naming the outcome, the owning module, what stays unchanged and
one test that would show the change works. Choose the path below.

| Request | Branch from current `origin/dev` | Finish line |
| --- | --- | --- |
| Try an idea | `exp/<topic>` | Demo, evidence and a decision |
| Ship a feature or fix a bug | `feat/<topic>` or `fix/<topic>` | Reviewed PR into `dev` and passing integration checks |
| Improve internals | `refactor/<topic>` or `chore/<topic>` | Same visible behavior, verified before and after |
| Prepare a version | `release/X.Y.Z` | [Validated release](docs/RELEASES.md#versioned-release) from `main` |

### Start clean

Run `git status -sb`, `git worktree list` and `git log -1 --oneline`.
Fetch origin before branching. Check local-only commits and preserve unrelated
edits. Reuse the current checkout for one task. For parallel work or a fixed
build use the [worktree guide](.agents/skills/worktree-lifecycle/SKILL.md).

- Read [AGENTS.md](AGENTS.md), [PROGRESS.md](PROGRESS.md), and
  [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).
- Check your branch and base. Read the [plan](docs/PLAN.md) and find the
  [owning module](docs/MODULES.md). Run its [focused tests](docs/TESTING.md).
- Keep changes inside the requested scope and preserve unrelated work.
- Update the plan when priorities change. Put architecture decisions in the
  architecture notes and dated test results in the progress log.
- Do not commit credentials, tokens, pairing codes, keystores, raw private
  screen captures, or generated build output.

### Automated checks

Run these from the root with Python 3.9 or newer. Refresh origin first.

| When | Command | What to review |
| --- | --- | --- |
| Before a PR | `python tools/workflow.py preflight` | Current branch, version, whitespace and files changed since the common base. Review untracked files separately. |
| Before a release PR | `python tools/workflow.py preflight --base main` | Release branch name and version increase over origin/main. Also check published codes in the [release guide](docs/RELEASES.md). |
| At handoff and release planning | `python tools/workflow.py audit` | Local and cached origin refs, worktrees and, on Windows, build buckets. Nothing is deleted. |

The [workflow-policy job](.github/workflows/workflow-policy.yml) rechecks PRs
on changes to code, draft state or target. It fails a non-draft `exp/` PR.
Only `release/X.Y.Z` with matching, increasing versions can pass for `main`.
The job also checks pushes to dev and main and compares numeric v tags to
the stable name after push. A failed job blocks merging only when required
by repository rules. It cannot undo a push or prove approval, signing or
device testing. See [test selection](docs/TESTING.md#choose-checks).

### Run an experiment

1. Write a short note in the task or draft PR. Include the owner, base SHA,
   question, success test, how to switch back and when to review. Default to
   the first demo. Set a review date for a longer trial.
2. Keep the prototype on its own branch. Use test data and a local dev build.
   Keep scratch files outside the repo. Check the package and signing key
   before installing. A dev build can replace a daily install and share its
   data. Use a separate test device or profile for risky changes.
3. Show the result next to the baseline, including one failure case. Record
   what was actually tried. A working demo still needs an explicit product
   decision. If nobody decides, leave it pending with the branch and SHA.
4. Record the decision in the same place. Keep a durable reference in the
   PR or [plan](docs/PLAN.md) for work that will outlive the task.

| Decision | Next action |
| --- | --- |
| Adopt | Move only accepted changes to a feature branch from fresh `dev`. Remove trial shortcuts, add regression tests and follow normal review. |
| Continue | Name the next question, owner and review date. Keep the branch isolated. |
| Pause | Record the branch, SHA, result and restart condition. Close the draft and free the test environment. |
| Keep the idea | Save the problem and lesson in the plan. Revisit from current code. |
| Drop | Record why, close the draft and leave the code out of integration. |

Example: try a compact chat list. Compare finding an old chat with the
current list, then test a search with no matches. If only the search is
accepted, take just that change through review. Leave the layout behind.

### Test and integrate

1. For a bug, reproduce it first and keep a failing test when possible.
   For new behavior, test the normal path and a failure or cancellation.
   Choose checks from the [test matrix](docs/TESTING.md#choose-checks).
2. Review `git diff --name-only` and `git diff --check`. Commit related code,
   tests and docs together with `git commit -s`. Keep unrelated work separate.
3. When authorized, push with upstream tracking and use the
   [PR template](.github/pull_request_template.md). Target `dev` for normal
   work. Draft PRs run CI. A feature branch push alone does not.
4. Check the latest PR revision, resolve review findings and get merge
   approval. After merge, verify the actual `dev` SHA and its CI. If it
   fails, hold publication and fix or review a revert. Check data migration
   safety before reverting. A merge does not publish an update.

### Close or hand off

- Preserve work and evidence first. Record the outcome, SHA, checks, gaps
  and any retained paths. Restore temporary settings and stop only services
  started for this task. Keep release artifacts and requested deliverables.
- Check tracked, untracked and ignored files. Remove only your own disposable
  output under `%TEMP%\hey-mike\<task>`. From the main checkout use
  `worktree.ps1 status` and the [safe removal procedure](.agents/skills/worktree-lifecycle/SKILL.md)
  for temporary worktrees and build buckets. Never clean the whole repo.
- Before branch deletion, check the exact tip against the merged PR and
  look for later work locally and remotely. For a squash, check the PR head
  and resulting changes. Obtain approval for deletion. Preserve unmerged
  work unless explicitly cleared for disposal. Age alone decides nothing.
- Return a free main checkout to `dev` after integration. Verify status and
  worktrees again. Report anything still open with an owner and next step.

At release planning, the release owner reviews open drafts, local and remote
branches, worktrees and build buckets. Match each to a task or a recorded
decision. Flag overdue trials and unknown owners for review. Do not silently
promote or discard them.

## Repository work by agents

Before an agent changes, reviews, builds, releases, cleans, or adds a skill,
read [repo-structure-guard](.agents/skills/repo-structure-guard/SKILL.md).
It is a development-repository skill and is not shipped in the APK. On-device
skills belong under `app/src/main/assets/agent_stack/skills/`.

## Licensing of your contribution

Hey Mike is dual-licensed: [AGPL-3.0](LICENSE) for everyone, plus a
[commercial license](LICENSE-COMMERCIAL.md) for closed-source use. To keep that
possible, every contribution is accepted under the
[Contributor License Agreement](CLA.md). You keep your copyright; you grant the
project the right to license your work under both.

Sign it once, in your first pull request description:

```
I have read the CLA and I hereby sign it: <your full name> <your email>
```

## Pull requests

- Use a focused branch and a conventional commit message.
- Explain the change, checks run, and remaining gaps.
- For UI or device work, say whether the result was tested on a real phone or
  only in a fixture/emulator.
- Keep production, release, and end-to-end claims tied to direct evidence.

Useful checks are listed in [Testing](docs/TESTING.md). Use the repository pull
request template when opening a PR.

## Issues

Use the [GitHub issue tracker](https://github.com/Yoni-Raich/hey-mike/issues)
for reproducible bugs and feature requests. Do not include secrets or private
screen content. Use [Security](SECURITY.md) for vulnerability reports.
