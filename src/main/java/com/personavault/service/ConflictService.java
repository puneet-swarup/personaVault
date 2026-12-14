/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.personavault.entity.ClaimConflict;
import com.personavault.entity.Fact;
import com.personavault.repository.ClaimConflictRepository;
import com.personavault.repository.FactRepository;

import lombok.extern.slf4j.Slf4j;

/**
 * Detects and manages disagreements between facts (ADR-020).
 *
 * <p>A contradiction is precise: two facts for the same entity and key whose validity
 * intervals overlap and whose values differ. That is not a correction and not evolution —
 * it is two documents telling different stories, and for exact values a human decides.
 * The service therefore records the pair, caps both confidences (ADR-021), and leaves the
 * decision to the review queue instead of letting whichever extraction ran last win.
 *
 * <p>Explicitly not a conflict: a value with no temporal overlap (the later one simply
 * supersedes), or the same value from another source (provenance is merged and confidence
 * rises). Both are handled by the caller.
 */
@Slf4j
@Service
public class ConflictService {

    /** Confidence ceiling while a value is disputed (ADR-021). */
    static final BigDecimal DISPUTED_CONFIDENCE_CAP = new BigDecimal("0.50");

    /** Resolution codes accepted from the review queue (ADR-020). */
    static final String RESOLUTION_A = "RESOLVED_A";

    static final String RESOLUTION_B = "RESOLVED_B";
    static final String RESOLUTION_CUSTOM = "RESOLVED_CUSTOM";
    static final String RESOLUTION_DISMISSED = "DISMISSED";

    private static final Set<String> RESOLUTIONS =
            Set.of(RESOLUTION_A, RESOLUTION_B, RESOLUTION_CUSTOM, RESOLUTION_DISMISSED);

    /** Confidence for the surviving value once a human picks a side. */
    static final BigDecimal RESOLVED_CONFIDENCE = new BigDecimal("0.95");

    private final ClaimConflictRepository conflictRepository;
    private final FactRepository factRepository;
    private final Clock clock;

    /**
     * Constructor injection.
     *
     * @param conflictRepository the review queue
     * @param factRepository used to persist confidence changes
     * @param clock clock for conflict timestamps
     */
    public ConflictService(ClaimConflictRepository conflictRepository, FactRepository factRepository, Clock clock) {
        this.conflictRepository = conflictRepository;
        this.factRepository = factRepository;
        this.clock = clock;
    }

    /**
     * Records a conflict for every open fact that disagrees with the candidate.
     *
     * <p>Both sides are capped at {@link #DISPUTED_CONFIDENCE_CAP}, so a disputed value is
     * visibly hedged everywhere it is shown.
     *
     * @param candidate the fact just extracted
     * @param existingOpenFacts the current facts already in the vault for the same key
     * @return the conflicts created, empty when the values agree or do not overlap
     */
    @Transactional
    public List<ClaimConflict> recordConflicts(Fact candidate, List<Fact> existingOpenFacts) {
        List<ClaimConflict> created = new ArrayList<>();
        String candidateValue = FactValues.canonical(candidate);

        for (Fact existing : existingOpenFacts) {
            if (Objects.equals(existing.getSourceDocId(), candidate.getSourceDocId())) {
                continue;
            }
            if (!temporallyOverlaps(existing, candidate)) {
                continue;
            }
            if (candidateValue.equals(FactValues.canonical(existing))) {
                continue;
            }
            if (conflictRepository.existsByFactAIdAndFactBIdAndStatus(
                    existing.getId(), candidate.getId(), ClaimConflict.STATUS_OPEN)) {
                continue;
            }
            created.add(conflictRepository.save(newConflict(existing, candidate)));
            cap(existing);
        }
        if (!created.isEmpty()) {
            cap(candidate);
            log.warn(
                    "Recorded {} conflict(s) for fact {} on entity {} key {}",
                    created.size(),
                    candidate.getId(),
                    candidate.getEntityId(),
                    candidate.getFactKey());
        }
        return created;
    }

    /**
     * True when an entity has an unresolved disagreement.
     *
     * @param entityId the entity to check
     * @return true when at least one conflict is open
     */
    @Transactional(readOnly = true)
    public boolean hasOpenConflicts(Long entityId) {
        return entityId != null && conflictRepository.existsByEntityIdAndStatus(entityId, ClaimConflict.STATUS_OPEN);
    }

    /**
     * Closes the conflicts that involve facts whose only source was deleted (ADR-026).
     *
     * <p>There is nothing left to adjudicate once the evidence is gone, so these are
     * dismissed with a note rather than left in the queue.
     *
     * @param factIds facts that are being marked stale
     * @param note why they were closed
     * @return how many conflicts were dismissed
     */
    @Transactional
    public int dismissForFacts(List<Long> factIds, String note) {
        if (factIds == null || factIds.isEmpty()) {
            return 0;
        }
        List<ClaimConflict> open = conflictRepository.findOpenConflictsTouching(factIds, ClaimConflict.STATUS_OPEN);
        for (ClaimConflict conflict : open) {
            conflict.setStatus(ClaimConflict.STATUS_DISMISSED);
            conflict.setResolutionNote(note);
            conflict.setResolvedAt(Instant.now(clock));
            conflictRepository.save(conflict);
        }
        if (!open.isEmpty()) {
            log.info("Dismissed {} conflict(s): {}", open.size(), note);
        }
        return open.size();
    }

    /**
     * Resolves a conflict from the review queue.
     *
     * @param conflictId the conflict to close
     * @param resolution RESOLVED_A, RESOLVED_B, RESOLVED_CUSTOM or DISMISSED
     * @param note optional note from the user
     * @return the closed conflict
     * @throws IllegalArgumentException when the conflict is unknown or the resolution invalid
     */
    @Transactional
    public ClaimConflict resolve(Long conflictId, String resolution, String note) {
        ClaimConflict conflict = conflictRepository
                .findById(conflictId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown conflict: " + conflictId));
        String status = resolution == null ? "" : resolution.toUpperCase(Locale.ROOT);
        if (!RESOLUTIONS.contains(status)) {
            throw new IllegalArgumentException("Unsupported resolution: " + resolution);
        }
        conflict.setStatus(status);
        conflict.setResolutionNote(note);
        conflict.setResolvedAt(Instant.now(clock));

        if (RESOLUTION_A.equals(status)) {
            keepWinner(conflict.getFactAId(), conflict.getFactBId(), conflict);
        } else if (RESOLUTION_B.equals(status)) {
            keepWinner(conflict.getFactBId(), conflict.getFactAId(), conflict);
        }
        ClaimConflict saved = conflictRepository.save(conflict);
        log.info("Conflict {} resolved as {} (entity {})", conflictId, status, conflict.getEntityId());
        return saved;
    }

    // The winner keeps the value; the loser is closed as superseded, never deleted.
    private void keepWinner(Long winnerId, Long loserId, ClaimConflict conflict) {
        conflict.setResolutionFactId(winnerId);
        factRepository.findById(winnerId).ifPresent(winner -> {
            winner.setConfidence(RESOLVED_CONFIDENCE);
            winner.setVerificationStatus("CONFIRMED");
            winner.setLastConfirmedAt(Instant.now(clock));
            factRepository.save(winner);
        });
        factRepository.findById(loserId).ifPresent(loser -> {
            if (loser.getValidTo() == null) {
                loser.setValidTo(LocalDate.now(clock).minusDays(1));
            }
            loser.setSupersededBy(winnerId);
            factRepository.save(loser);
        });
    }

    private void cap(Fact fact) {
        if (fact.getConfidence() == null || fact.getConfidence().compareTo(DISPUTED_CONFIDENCE_CAP) > 0) {
            fact.setConfidence(DISPUTED_CONFIDENCE_CAP);
            factRepository.save(fact);
        }
    }

    private ClaimConflict newConflict(Fact existing, Fact candidate) {
        ClaimConflict conflict = new ClaimConflict();
        conflict.setEntityId(candidate.getEntityId());
        conflict.setFactKey(candidate.getFactKey());
        conflict.setFactAId(existing.getId());
        conflict.setFactBId(candidate.getId());
        conflict.setStatus(ClaimConflict.STATUS_OPEN);
        conflict.setCreatedAt(Instant.now(clock));
        return conflict;
    }

    /**
     * True when two facts' validity intervals overlap.
     *
     * <p>A null bound means "unbounded", so two facts with no stated validity always
     * overlap — which is the common case for extracted facts and exactly why a changed
     * value has to be confirmed rather than assumed.
     *
     * @param a one fact
     * @param b the other fact
     * @return true when both could be true at the same time
     */
    static boolean temporallyOverlaps(Fact a, Fact b) {
        boolean aStartsBeforeBEnds = a.getValidFrom() == null
                || b.getValidTo() == null
                || !a.getValidFrom().isAfter(b.getValidTo());
        boolean bStartsBeforeAEnds = b.getValidFrom() == null
                || a.getValidTo() == null
                || !b.getValidFrom().isAfter(a.getValidTo());
        return aStartsBeforeBEnds && bStartsBeforeAEnds;
    }
}
