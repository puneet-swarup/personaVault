# Prior context — before the session log

> **This is not a transcript.** Conversations before 2026-11-24 were not recorded, and no
> verbatim record of them exists anywhere reachable. What follows is a summary from two
> sources, both marked: the repository's own ADRs, and the assistant's long-term memory of
> the user. Nothing here is reconstructed from imagination; where a detail is uncertain it
> says so.

## What the repository records

The ADRs are dated and are the best record of the design period that preceded this log:

| Date | Event |
|---|---|
| 2026-09-20 | v0.1.0 — ingestion (Tika + PGVector), RAG chat with streaming, Spring Security login, quality toolchain, CI/CD. ADR-011 accepted. |
| 2026-10-29 | ADR-015 … ADR-027 proposed in one sitting: the three-tier truth model, the generic entity/fact model, temporal validity, confidence and provenance, the wiki on disk, answer routing, corrections, telemetry, the deletion cascade, domain expansion. |

The decisions of that period are in `docs/adr/`. The reasoning behind them was not written
down beyond what each ADR says.

## What memory holds about the wider work

The user (Puneet Swarup) is a technical architect of about twenty years, based in Karjat,
Maharashtra, independent since May 2026. Alongside personaVault, the work known to the
assistant includes:

- a bakery app (**hod app**) for House of Desserts (Mahek Prasoon Swarup, a home bakery in
  Neral, Karjat): a Costing & Pricing module with family recipes, per-size packaging, three
  pricing methods, bulk entry and framework-free domain rules
- a **call-recorder** app on GitHub (`puneet-swarup/call-recorder`): ActionSpec schedules,
  DB migration 1→2, interval schedules; both-sides recording still unproven and wanted
- a private **autotrader** repository: a paper rebalancer on an Oracle VM (`hod-vnic`),
  ₹5 lakh in 15 equal-weighted stocks rebalanced yearly, with a kill switch and a Telegram
  bot; a separate momentum ledger (`msoverlay`) paper-trading since 2026-12-15
- **api-audit-logging**, a Spring Boot audit-logging library published on Maven Central
  (`io.github.puneet-swarup`), and a Tuya LAN library published on Maven Central and NuGet
- **Battery Guardian** (Android and Windows) with a shared Rust core
- **Agensi** Spring skills; a council-build plan covering `ai-council`, `mantrana` and
  `forge-agent`
- **PortableLM**, set up on an i7-10510U / 16 GB laptop

These are background, not decisions of this project. Where a fact here conflicts with a
later conversation, the later conversation wins.

## What is lost

The verbatim prompts and replies of every conversation before 2026-11-24. If those
conversations matter, they must be summarised from memory as above, and the summary marked
as a summary. The session log starts at 2026-11-24 and records every conversation from
then on.
