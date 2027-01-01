# Session log

Every conversation that changes this project is recorded here, in the repository, so the
reasoning survives the chat window. The record is the project's narrative memory: what was
asked, what was found, what was decided and why, and what was left open.

## Why

A decision made in a chat is lost as soon as the window closes. The code keeps the result
but not the reasoning: why the wiki is markdown on disk, why the fact tier does not call a
model, why a contradiction is queued instead of overwritten. This directory keeps that.

## One file per session

```
docs/sessions/
  README.md                       this protocol
  index.md                        one row per session, newest first
  2026-11-24_2027-01-01_personavault-wiki-vault.md
  prior-context.md                what is known about work before logging began
```

Name: `YYYY-MM-DD_YYYY-MM-DD_slug.md` — start date, end date, short topic slug.

A session is one continuous conversation. If a conversation spans days it keeps one file
and the end date moves. A new conversation starts a new file.

## Format

Markdown, with a YAML frontmatter block:

```yaml
---
session: 2026-11-24_2027-01-01_personavault-wiki-vault
start: 2026-11-24
end: 2027-01-01
repo: puneet-swarup/personaVault
topic: one line
outcome: one line — what the repository looks like afterwards
decisions:
  - the decision, in one line
open:
  - what was left undone, and why
---
```

Then the transcript, oldest first. One section per message:

```markdown
### 3 · 2026-11-24 — User

The message, verbatim.

### 3 · 2026-11-24 — Assistant

The reply, verbatim, including the checks that were run and what could not be checked.

**Actions:** `src/...`, commit `abc1234`, PR #N merged.
```

Rules:

1. **User messages are verbatim.** Never paraphrase, never tidy a typo.
2. **Assistant replies are verbatim** for the substance. Tool output is not pasted; the
   conclusion drawn from it is.
3. **Every decision carries its reason and the alternative that was rejected**, in the
   words used at the time.
4. **Every claim that was not verified is marked.** "Not checked" is part of the record.
5. **Never omit a reversal.** If something was decided and later changed, both stay, with
   the date of the change.
6. **No secrets.** No tokens, passwords or keys. A path to a credential is fine, its value
   is not.
7. **Append, do not rewrite.** A later turn corrects an earlier one by adding to it, not by
   editing history.

## When it is written

At the end of every session that changed the repository, or that produced a decision worth
remembering, and after any turn that changes a decision already recorded. The file is
committed with the change it describes — a PR that changes behaviour carries the session
entry that explains it.

## How to use it

Read `index.md` first for the shape of the work, then the session file for the reasoning,
then the ADR it points at for the settled decision. An ADR is the decision; a session file
is how it was reached.

## Gaps

Conversations before 2026-11-24 were not recorded. `prior-context.md` holds what is known
about them from memory — a summary, not a transcript, and marked as such. Nothing in this
directory is reconstructed from imagination: a gap stays a gap.
