/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.personavault.entity.ClaimConflict;
import com.personavault.entity.Fact;
import com.personavault.entity.Policy;
import com.personavault.entity.VaultEntity;
import com.personavault.repository.FactRepository;

import lombok.extern.slf4j.Slf4j;

/**
 * Turns an extracted policy into Tier 2 truth: one entity plus typed facts (ADR-017).
 *
 * <p>Four outcomes are possible for each field, and the difference matters:
 * <ul>
 *   <li><b>Same document, same value</b> — nothing to do; re-extraction is idempotent.</li>
 *   <li><b>Another document, same value</b> — the fact is confirmed, not duplicated:
 *       confidence rises and {@code lastConfirmedAt} moves (ADR-020, non-conflict).</li>
 *   <li><b>Different value, no temporal overlap</b> — normal evolution; the older fact is
 *       closed with {@code validTo} and {@code supersededBy} (ADR-019).</li>
 *   <li><b>Different value, overlapping validity</b> — a contradiction; both facts stay open
 *       with capped confidence and a {@link ClaimConflict} is queued for a human (ADR-020).</li>
 * </ul>
 */
@Slf4j
@Service
public class FactIngestionService {

    /** Entity type used for policies in the vault (ADR-017). */
    static final String POLICY_ENTITY_TYPE = "POLICY";

    /** Extraction schema id recorded on the entity (ADR-018). */
    static final String POLICY_SCHEMA_ID = "insurance-policy";

    /** Base confidence for a schema-guided LLM extraction (ADR-021). */
    static final BigDecimal LLM_CONFIDENCE = new BigDecimal("0.75");

    /** Boost when a second document states the same value (ADR-021). */
    static final BigDecimal CONFIRMATION_BOOST = new BigDecimal("0.03");

    /** Confidence ceiling for a confirmed fact (ADR-021). */
    static final BigDecimal MAX_CONFIDENCE = new BigDecimal("0.99");

    /** ISO currency assumed for policy amounts until the schema carries currency. */
    static final String DEFAULT_CURRENCY = "INR";

    /** Fact value type for monetary amounts (ADR-017). */
    static final String MONEY_TYPE = "MONEY";

    /** Fact value type for dates (ADR-017). */
    static final String DATE_TYPE = "DATE";

    /** Fact value type for plain text (ADR-017). */
    static final String STRING_TYPE = "STRING";

    private final FactService factService;
    private final FactRepository factRepository;
    private final ConflictService conflictService;
    private final Clock clock;

    /**
     * Constructor injection.
     *
     * @param factService the single write path for facts
     * @param factRepository reads used to detect duplicates and supersession
     * @param conflictService records contradictions for review (ADR-020)
     * @param clock clock for first-seen and validity timestamps
     */
    public FactIngestionService(
            FactService factService, FactRepository factRepository, ConflictService conflictService, Clock clock) {
        this.factService = factService;
        this.factRepository = factRepository;
        this.conflictService = conflictService;
        this.clock = clock;
    }

    /**
     * Records an extracted policy as an entity with one fact per populated field.
     *
     * @param documentId the document the values were extracted from, used as provenance
     * @param policy the extracted policy
     * @param sumInsured the sum insured, when the document states one
     * @param maturityDate the maturity date, when the document states one
     * @return the vault entity the facts hang off
     */
    @Transactional
    public VaultEntity recordPolicyFacts(
            Long documentId, Policy policy, BigDecimal sumInsured, LocalDate maturityDate) {
        Objects.requireNonNull(documentId, "documentId is required as fact provenance");
        Objects.requireNonNull(policy, "policy is required");

        String canonicalName = canonicalName(policy, documentId);
        VaultEntity entity = factService.findOrCreateEntity(POLICY_ENTITY_TYPE, canonicalName, POLICY_SCHEMA_ID);

        recordText(entity, documentId, "policyNumber", canonicalName);
        recordText(entity, documentId, "insurerName", trimToNull(policy.getInsurerName()));
        recordText(entity, documentId, "policyType", trimToNull(policy.getPolicyType()));
        recordText(entity, documentId, "premiumFrequency", trimToNull(policy.getPremiumFrequency()));
        recordDate(entity, documentId, "effectiveDate", policy.getEffectiveDate());
        recordDate(entity, documentId, "expiryDate", policy.getExpiryDate());
        recordDate(entity, documentId, "maturityDate", maturityDate);
        recordMoney(entity, documentId, "annualPremium", policy.getAnnualPremium());
        recordMoney(entity, documentId, "sumInsured", sumInsured);

        log.debug("Recorded vault facts for {} from document {}", canonicalName, documentId);
        return entity;
    }

    private static String canonicalName(Policy policy, Long documentId) {
        String number = trimToNull(policy.getPolicyNumber());
        return number != null ? number : "POLICY-" + documentId;
    }

    private void recordText(VaultEntity entity, Long documentId, String key, String value) {
        if (value == null) {
            return;
        }
        recordIfChanged(entity, documentId, key, STRING_TYPE, value, null, null);
    }

    private void recordDate(VaultEntity entity, Long documentId, String key, LocalDate value) {
        if (value == null) {
            return;
        }
        recordIfChanged(entity, documentId, key, DATE_TYPE, null, null, value);
    }

    private void recordMoney(VaultEntity entity, Long documentId, String key, BigDecimal value) {
        if (value == null) {
            return;
        }
        recordIfChanged(entity, documentId, key, MONEY_TYPE, null, value, null);
    }

    // Applies the four-outcome rule described in the class comment.
    private void recordIfChanged(
            VaultEntity entity,
            Long documentId,
            String key,
            String valueType,
            String text,
            BigDecimal num,
            LocalDate date) {
        String candidate = FactValues.candidate(valueType, text, num, date);
        List<Fact> current = factRepository.findByEntityIdAndFactKeyAndValidToIsNull(entity.getId(), key);

        Fact alreadyAgreed = matchingFact(current, candidate);
        if (alreadyAgreed != null) {
            if (documentId.equals(alreadyAgreed.getSourceDocId())) {
                log.debug("Fact {}.{} unchanged for document {} — not rewritten", entity.getId(), key, documentId);
            } else {
                confirm(alreadyAgreed);
            }
            return;
        }

        Fact saved = factService.recordFact(buildFact(entity, documentId, key, valueType, text, num, date));
        List<ClaimConflict> conflicts = conflictService.recordConflicts(saved, current);
        if (conflicts.isEmpty()) {
            supersede(current, saved);
        } else {
            log.warn(
                    "Fact {}.{} is disputed; keeping {} open value(s) for review", entity.getId(), key, current.size());
        }
    }

    // Returns the existing fact that already states this value, if any.
    private static Fact matchingFact(List<Fact> current, String candidate) {
        for (Fact existing : current) {
            if (candidate.equals(FactValues.canonical(existing))) {
                return existing;
            }
        }
        return null;
    }

    private Fact buildFact(
            VaultEntity entity,
            Long documentId,
            String key,
            String valueType,
            String text,
            BigDecimal num,
            LocalDate date) {
        Fact fact = new Fact();
        fact.setEntityId(entity.getId());
        fact.setFactKey(key);
        fact.setValueType(valueType);
        fact.setValueText(text);
        fact.setValueNum(num);
        fact.setValueDate(date);
        if (MONEY_TYPE.equals(valueType)) {
            fact.setCurrency(DEFAULT_CURRENCY);
        }
        fact.setConfidence(LLM_CONFIDENCE);
        fact.setExtractedBy("LLM");
        fact.setSourceDocId(documentId);
        fact.setFirstSeenAt(Instant.now(clock));
        return fact;
    }

    // A second document stating the same value is corroboration, not a new fact.
    private void confirm(Fact existing) {
        BigDecimal raised = existing.getConfidence() == null
                ? LLM_CONFIDENCE
                : existing.getConfidence().add(CONFIRMATION_BOOST);
        existing.setConfidence(raised.min(MAX_CONFIDENCE));
        existing.setLastConfirmedAt(Instant.now(clock));
        factRepository.save(existing);
        log.info(
                "Fact {}.{} confirmed by a second source (confidence now {})",
                existing.getEntityId(),
                existing.getFactKey(),
                existing.getConfidence());
    }

    // Normal evolution: the replaced values stop being current, but are never deleted.
    private void supersede(List<Fact> current, Fact replacement) {
        LocalDate closedOn = LocalDate.now(clock).minusDays(1);
        for (Fact existing : current) {
            existing.setValidTo(closedOn);
            existing.setSupersededBy(replacement.getId());
            factRepository.save(existing);
            log.info(
                    "Fact {}.{} superseded by fact {} (was: {})",
                    existing.getEntityId(),
                    existing.getFactKey(),
                    replacement.getId(),
                    FactValues.canonical(existing));
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
