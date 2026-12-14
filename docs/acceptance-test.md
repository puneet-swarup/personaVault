# Acceptance Test — Phase 1

Run this after `docker compose up -d` + `ollama serve` + `mvn spring-boot:run`.

## Prerequisites
- PostgreSQL running: `docker compose up -d`
- Ollama running: `ollama serve`
- Models pulled: `ollama pull llama3:8b && ollama pull nomic-embed-text`
- App running: `./mvnw spring-boot:run`

## Test 1: Upload

1. Open http://localhost:8080 → login (`admin` / `admin`)
2. Go to **Documents**
3. Drag-drop a real PDF (e.g., a sample insurance policy)
4. **Expected:** Progress shows "✅ filename — N chunks"
5. **Expected:** Document appears in the table with correct name, type, size, chunk count

## Test 2: Q&A (grounded answer)

1. Go to **Chat**
2. Ask: "When does my [policy type] policy renew?"
3. **Expected:** Streaming response with a specific date
4. **Expected:** Response references the source document
5. **Expected:** Response time < 10 seconds

## Test 3: Q&A (negative — not in docs)

1. Ask: "What is the capital of France?"
2. **Expected:** "I don't have this information in your documents" or similar
3. **Expected:** Does NOT hallucinate an answer

## Test 4: Follow-up

1. After Test 2, ask: "What is the premium for that policy?"
2. **Expected:** Grounded answer referencing the same document

## Test 5: Restart resilience

1. Stop the app (Ctrl+C)
2. Restart: `./mvnw spring-boot:run`
3. Go to Documents → document list still shows the uploaded file
4. Go to Chat → ask the same question → still works (vectors persist in Postgres)

## Test 6: Offline

1. Disable network (or stop Ollama temporarily, then restart it)
2. Ask a question → works (no outbound calls)
3. Confirm in browser DevTools → Network tab: zero requests to external domains   

## Phase 2 Tests

### Test 7: Structured Extraction
1. Upload `sample_health_policy.txt` with category "Health Insurance"
2. Wait 10-30s (async extraction)
3. **Expected:** `policies` table has a row with `policyNumber=HP-2025-00123`, `expiryDate=2026-03-14`, `verified=false`
4. Verify: `docker exec -it personavault-db psql -U personavault -d personavault -c "SELECT * FROM policies;"`

### Test 8: Category-Filtered Chat
1. Upload a health policy AND a car policy
2. In Chat, select category "Health Insurance"
3. Ask: "What is my policy number?"
4. **Expected:** Returns ONLY the health policy number (not car)

### Test 9: Delete Cascade
1. Upload a document → wait for extraction
2. Verify policy exists in DB
3. Click Delete → confirm
4. **Expected:** Document gone from list, policy row deleted, file gone from `./data/documents/`, vectors gone from `ai_vector_store`
5. Ask a question about the deleted doc → "I don't have this information"

### Test 10: Renewal Alert
1. Manually insert a policy with expiry in 20 days:
   ```sql
   INSERT INTO policies (policy_number, insurer_name, policy_type, expiry_date, annual_premium, document_id, verified)
   VALUES ('TEST-001', 'Test Insurer', 'HEALTH', CURRENT_DATE + 20, 15000, 1, true);   
2. Wait for next 8 AM (or restart app to trigger startup catch-up)
3. Expected: Notification in DB: SELECT * FROM notifications WHERE type='RENEWAL';

## Phase 2.5 Tests — Knowledge Vault & Wiki (ADR-017, ADR-022)

### Test 11: Facts written on ingest
1. Upload `sample_health_policy.txt` with category "Health Insurance"
2. Wait 10-30s (async extraction), then:
   ```sql
   SELECT e.entity_type, e.canonical_name, f.fact_key, f.value_type, f.value_text, f.source_doc_id
   FROM entity e JOIN fact f ON f.entity_id = e.id
   WHERE e.entity_type = 'POLICY';
   ```
3. **Expected:** one `POLICY` entity per policy number, and one fact per populated field
   (`policyNumber`, `insurerName`, `policyType`, `effectiveDate`, `expiryDate`,
   `annualPremium`, `premiumFrequency`)
4. **Expected:** every fact has `source_doc_id` set (provenance is mandatory, ADR-021)

### Test 12: Wiki page compiled on ingest
1. After Test 11, list the vault:
   ```bash
   ls -R ./data/wiki
   ```
2. **Expected:** `./data/wiki/entity/policy-<policy-number>.md` exists
3. **Expected:** `./data/wiki/index.md` exists and links the page as `[[policy-<number>|<number>]]`
4. Open the page. **Expected:** YAML frontmatter with `slug`, `type: entity`,
   `lastCompiledAt`, `version: 1`, `needsReview`, `sourceRefs: [doc:N]`, `factRefs: [...]`
5. **Expected:** every row of the `## Facts` table ends with `[^f:<id>]` and each id has a
   matching `[^f:<id>]: from <file name>` line under `## Sources`

### Test 13: Provenance gate rejects an uncited page
1. Delete a footnote line from a compiled page, then trigger a recompile (restart the app,
   wait for the 02:30 run, or call `WikiCompilerService.compileAll()` from a scratch test —
   the HTTP recompile endpoint is Phase 4)
2. **Expected:** the page is rewritten with the footnote restored
3. **Expected:** in the app log, no page is ever written with an uncited claim —
   `WikiPageValidationException` appears instead if the renderer regresses

### Test 14: Re-ingest is idempotent, change creates history
1. Upload the same policy document again
2. **Expected:** `fact` row count for that entity is unchanged (same document + same value
   is not rewritten)
3. Upload a renewal document with a higher premium for the same policy number
4. **Expected:** a new `annualPremium` fact exists, and the previous one has `valid_to` set
   and `superseded_by` pointing at the new fact
5. **Expected:** the page shows the new premium under `## Facts` and the old one under
   `## History` with its validity period

### Test 15: Vault opens in Obsidian
1. In Obsidian: *Open folder as vault* -> select `./data/wiki`
2. **Expected:** pages open, `[[wikilinks]]` resolve, graph view shows entity nodes
3. **Expected:** hand-editing a page does not break the app; the next recompile overwrites it

## Phase 3 Tests — Wiki-Aware Chat (ADR-023)

### Test 16: Exact-value question answered from the wiki page
1. Ensure Test 12 passed (a page exists for your policy)
2. In Chat, ask: "When does my HP-2025-00123 policy expire?"
3. **Expected:** a chip above the answer reads "Answered from wiki page: HP-2025-00123"
4. **Expected:** the answer states the expiry date with a `[^f:…]` marker, and the date matches
   the `expiryDate` row in `./data/wiki/entity/policy-hp-2025-00123.md`
5. **Expected:** app log shows `Routing: FACT answered from wiki page 'policy-hp-2025-00123'`

### Test 17: Synthesis question answered from the page's History section
1. After Test 14 (a premium change created history), ask:
   "How has my premium changed?"
2. **Expected:** chip reads "Answered from wiki page: …"
3. **Expected:** the answer names both the old and the new premium and when each applied —
   the values only exist together on that page, not in any single document chunk
4. **Expected:** no vector search happens (log shows no `QuestionAnswerAdvisor` retrieval)

### Test 18: Unrelated question still falls back to document search
1. Ask: "What are the exclusions in the maternity clause?"
2. **Expected:** chip reads "Answered from your documents"
3. **Expected:** the answer still cites the source document, exactly as before this change

### Test 19: Vault empty → behaviour unchanged
1. Stop the app, `mv data/wiki data/wiki.bak`, restart
2. Ask "When does my policy expire?"
3. **Expected:** chip reads "Answered from your documents" — the app degrades to pre-vault
   behaviour rather than failing
4. Restore: `mv data/wiki.bak data/wiki`

## Phase 3 Tests — Truth Maintenance (ADR-020, ADR-023, ADR-026)

### Test 20: Exact-value answer with no model call
1. Ask: "When does my HP-2025-00123 policy expire?"
2. **Expected:** the chip reads "Answered from wiki page: HP-2025-00123" and the answer
   arrives almost instantly
3. **Expected:** the answer is one sentence ending in a `[^f:…]` marker, with a confidence
   percentage and the source file name
4. **Expected:** the app log shows `Routing: FACT answered without a model (fact N)` and no
   Ollama request is logged

### Test 21: Contradiction is queued, not overwritten
1. Upload policy A with premium 24,000 (wait for extraction)
2. Upload a different document for the same policy number with premium 31,000
3. **Expected:** `claim_conflict` has one OPEN row for `annualPremium`:
   ```sql
   SELECT fact_key, status, fact_a_id, fact_b_id FROM claim_conflict WHERE status='OPEN';
   ```
4. **Expected:** both facts still open (`valid_to IS NULL`), both with confidence 0.50
5. **Expected:** the wiki page has `needsReview: true` and shows both values at 50%
6. Resolve it: `UPDATE claim_conflict SET status='RESOLVED_A' ...` or call the resolve API
7. **Expected:** the winning fact is CONFIRMED at 95%, the loser has `valid_to` set and
   `superseded_by` pointing at the winner

### Test 22: Deleting a document invalidates its facts
1. Note a fact id and its page (Test 11/12)
2. Delete that document in the UI
3. **Expected:** the fact row still exists with `verification_status = 'STALE'` and
   `last_confirmed_at IS NULL` — history is kept, evidence is not asserted
4. **Expected:** the wiki page no longer shows that value, and is recompiled with
   `needsReview: true`; if every fact came from the deleted document, the page says
   "_No current facts: every source for this entity was deleted._"
5. **Expected:** any conflict involving the stale fact is `DISMISSED` with note
   "source document deleted"

### Test 23: Sum insured and maturity are captured
1. Upload a policy document that states a sum insured and a maturity date
2. **Expected:** facts `sumInsured` (MONEY, INR) and `maturityDate` (DATE) exist for the entity
3. Ask "What is my sum insured?" → **Expected:** answered from the fact tier with Indian
   digit grouping, e.g. "The sum insured for HP-2025-00123 is INR 5,00,000."
