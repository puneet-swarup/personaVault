-- V8: contradiction detection and review queue (ADR-020).
-- A conflict is two facts for the same entity + key whose validity overlaps and whose
-- values differ. Exact values need a human decision, so a conflict is recorded rather
-- than one fact silently overwriting the other.
--
-- The table is append-only except for resolution columns: history of disputes is part
-- of the vault's audit trail.

CREATE TABLE claim_conflict (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    entity_id           BIGINT      NOT NULL REFERENCES entity(id),
    fact_key            VARCHAR(80) NOT NULL,
    fact_a_id           BIGINT      NOT NULL REFERENCES fact(id),
    fact_b_id           BIGINT      NOT NULL REFERENCES fact(id),
    status              VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    resolution_fact_id  BIGINT      REFERENCES fact(id),
    resolution_note     TEXT,
    resolved_at         TIMESTAMP WITH TIME ZONE,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_claim_conflict_status
        CHECK (status IN ('OPEN', 'RESOLVED_A', 'RESOLVED_B', 'RESOLVED_CUSTOM', 'DISMISSED'))
);

-- Review queue: "what needs a human decision right now".
CREATE INDEX idx_claim_conflict_status ON claim_conflict (status, created_at);

-- Wiki compiler: "does this entity's page need a review flag".
CREATE INDEX idx_claim_conflict_entity ON claim_conflict (entity_id, status);

-- Deletion cascade (ADR-026): close conflicts whose evidence went away.
CREATE INDEX idx_claim_conflict_facts ON claim_conflict (fact_a_id, fact_b_id);
