/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.entity;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

// Two facts that disagree about the same entity and key (ADR-020).
// A row exists so the disagreement is visible and resolvable instead of one value
// quietly winning: for exact values (dates, amounts, IDs) a human decides which is right.
@Getter
@Setter
@Entity
@Table(name = "claim_conflict")
public class ClaimConflict {

    /** Open: awaiting a decision. */
    public static final String STATUS_OPEN = "OPEN";

    /** Closed by a source deletion: nothing to decide any more (ADR-026). */
    public static final String STATUS_DISMISSED = "DISMISSED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "entity_id", nullable = false)
    private Long entityId;

    @Column(name = "fact_key", nullable = false, length = 80)
    private String factKey;

    // The fact already in the vault.
    @Column(name = "fact_a_id", nullable = false)
    private Long factAId;

    // The newly extracted fact that disagrees with it.
    @Column(name = "fact_b_id", nullable = false)
    private Long factBId;

    // OPEN, RESOLVED_A, RESOLVED_B, RESOLVED_CUSTOM, DISMISSED.
    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "resolution_fact_id")
    private Long resolutionFactId;

    @Column(name = "resolution_note")
    private String resolutionNote;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
