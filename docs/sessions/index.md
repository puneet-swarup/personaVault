# Session index

One row per recorded conversation, newest first. Read the file for the reasoning; the ADR it
points at holds the settled decision.

| Session | Dates | Topic | Outcome |
|---|---|---|---|
| [2026-11-24 → 2027-01-01](2026-11-24_2027-01-01_personavault-wiki-vault.md) | 2026-11-24 → 2027-01-01 | git hooks, wiki vault (ADR-022), answer routing (ADR-023), icon, CI, truth maintenance (ADR-020, ADR-026) | PRs #1, #2 merged; `main` at `ab628cb` |

## Gaps

Conversations before 2026-11-24 were not recorded and cannot be recovered: the platform
keeps transcripts in the model's context, not on disk. [`prior-context.md`](prior-context.md)
holds what is known about that period from memory and from the repository's own ADRs — a
summary, not a transcript.
