/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.personavault.entity.ClaimConflict;
import com.personavault.entity.Fact;
import com.personavault.repository.ClaimConflictRepository;
import com.personavault.repository.FactRepository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("ConflictService")
class ConflictServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-24T10:15:30Z"), ZoneOffset.UTC);

    @Mock
    private ClaimConflictRepository conflictRepository;

    @Mock
    private FactRepository factRepository;

    private ConflictService service;

    @BeforeEach
    void setUp() {
        service = new ConflictService(conflictRepository, factRepository, CLOCK);
    }

    private static Fact fact(long id, long entityId, long docId, String text) {
        Fact fact = new Fact();
        ReflectionTestUtils.setField(fact, "id", id);
        fact.setEntityId(entityId);
        fact.setFactKey("policyNumber");
        fact.setValueType("STRING");
        fact.setValueText(text);
        fact.setSourceDocId(docId);
        fact.setConfidence(new BigDecimal("0.75"));
        fact.setVerificationStatus("EXTRACTED");
        return fact;
    }

    @Test
    @DisplayName("should record a conflict when two documents disagree with no time separation")
    void shouldRecordConflict() {
        Fact existing = fact(1L, 7L, 3L, "HP-1");
        Fact candidate = fact(2L, 7L, 9L, "HP-2");
        when(conflictRepository.save(any(ClaimConflict.class))).thenAnswer(inv -> inv.getArgument(0));
        when(factRepository.save(any(Fact.class))).thenAnswer(inv -> inv.getArgument(0));

        List<ClaimConflict> created = service.recordConflicts(candidate, List.of(existing));

        assertEquals(1, created.size(), "one disagreement should be queued");
        assertEquals(ClaimConflict.STATUS_OPEN, created.getFirst().getStatus(), "conflict should be open");
        assertEquals(1L, created.getFirst().getFactAId(), "fact A should be the stored fact");
        assertEquals(2L, created.getFirst().getFactBId(), "fact B should be the new fact");
    }

    @Test
    @DisplayName("should cap both disputed values so they are visibly hedged")
    void shouldCapConfidence() {
        Fact existing = fact(1L, 7L, 3L, "HP-1");
        Fact candidate = fact(2L, 7L, 9L, "HP-2");
        when(conflictRepository.save(any(ClaimConflict.class))).thenAnswer(inv -> inv.getArgument(0));
        when(factRepository.save(any(Fact.class))).thenAnswer(inv -> inv.getArgument(0));

        service.recordConflicts(candidate, List.of(existing));

        assertEquals(
                0,
                ConflictService.DISPUTED_CONFIDENCE_CAP.compareTo(existing.getConfidence()),
                "stored fact should be capped");
        assertEquals(
                0,
                ConflictService.DISPUTED_CONFIDENCE_CAP.compareTo(candidate.getConfidence()),
                "new fact should be capped");
    }

    @Test
    @DisplayName("should not queue anything when the values agree")
    void shouldIgnoreAgreement() {
        Fact existing = fact(1L, 7L, 3L, "HP-1");
        Fact candidate = fact(2L, 7L, 9L, "HP-1");

        assertTrue(service.recordConflicts(candidate, List.of(existing)).isEmpty(), "same value is not a conflict");
        verify(conflictRepository, never()).save(any());
    }

    @Test
    @DisplayName("should not treat a re-read of the same document as a conflict")
    void shouldIgnoreSameDocument() {
        Fact existing = fact(1L, 7L, 3L, "HP-1");
        Fact candidate = fact(2L, 7L, 3L, "HP-2");

        assertTrue(service.recordConflicts(candidate, List.of(existing)).isEmpty(), "same source is a correction");
    }

    @Test
    @DisplayName("should not treat sequential validity as a conflict")
    void shouldIgnoreNonOverlappingPeriods() {
        Fact existing = fact(1L, 7L, 3L, "HP-1");
        existing.setValidFrom(LocalDate.of(2024, 4, 1));
        existing.setValidTo(LocalDate.of(2025, 3, 31));
        Fact candidate = fact(2L, 7L, 9L, "HP-2");
        candidate.setValidFrom(LocalDate.of(2025, 4, 1));

        assertTrue(service.recordConflicts(candidate, List.of(existing)).isEmpty(), "evolution is not a conflict");
    }

    @Test
    @DisplayName("should not record the same pair twice")
    void shouldBeIdempotent() {
        Fact existing = fact(1L, 7L, 3L, "HP-1");
        Fact candidate = fact(2L, 7L, 9L, "HP-2");
        when(conflictRepository.existsByFactAIdAndFactBIdAndStatus(1L, 2L, ClaimConflict.STATUS_OPEN))
                .thenReturn(true);

        assertTrue(service.recordConflicts(candidate, List.of(existing)).isEmpty(), "duplicate pair must be skipped");
    }

    @Test
    @DisplayName("should report whether an entity has an open dispute")
    void shouldReportOpenConflicts() {
        when(conflictRepository.existsByEntityIdAndStatus(7L, ClaimConflict.STATUS_OPEN))
                .thenReturn(true);

        assertTrue(service.hasOpenConflicts(7L), "open dispute should be reported");
        assertFalse(service.hasOpenConflicts(null), "a null entity has no disputes");
    }

    @Test
    @DisplayName("should dismiss conflicts whose evidence was deleted")
    void shouldDismissForDeletedFacts() {
        ClaimConflict open = new ClaimConflict();
        open.setStatus(ClaimConflict.STATUS_OPEN);
        when(conflictRepository.findOpenConflictsTouching(List.of(1L, 2L), ClaimConflict.STATUS_OPEN))
                .thenReturn(List.of(open));
        when(conflictRepository.save(any(ClaimConflict.class))).thenAnswer(inv -> inv.getArgument(0));

        assertEquals(
                1,
                service.dismissForFacts(List.of(1L, 2L), "source document deleted"),
                "one conflict should be closed");
        assertEquals(ClaimConflict.STATUS_DISMISSED, open.getStatus(), "conflict should be dismissed");
        assertEquals("source document deleted", open.getResolutionNote(), "note should record why");
        assertNotNull(open.getResolvedAt(), "resolution time should be set");
    }

    @Test
    @DisplayName("should do nothing when there are no facts to dismiss for")
    void shouldSkipEmptyDismissal() {
        assertEquals(0, service.dismissForFacts(List.of(), "nothing"), "no facts means no work");
    }

    @Test
    @DisplayName("should confirm the winning fact and close the losing one")
    void shouldResolveInFavourOfA() {
        ClaimConflict conflict = new ClaimConflict();
        conflict.setStatus(ClaimConflict.STATUS_OPEN);
        conflict.setEntityId(7L);
        conflict.setFactAId(1L);
        conflict.setFactBId(2L);
        Fact winner = fact(1L, 7L, 3L, "HP-1");
        Fact loser = fact(2L, 7L, 9L, "HP-2");

        when(conflictRepository.findById(5L)).thenReturn(Optional.of(conflict));
        when(conflictRepository.save(any(ClaimConflict.class))).thenAnswer(inv -> inv.getArgument(0));
        when(factRepository.findById(1L)).thenReturn(Optional.of(winner));
        when(factRepository.findById(2L)).thenReturn(Optional.of(loser));
        when(factRepository.save(any(Fact.class))).thenAnswer(inv -> inv.getArgument(0));

        ClaimConflict resolved = service.resolve(5L, "resolved_a", "user picked the newer document");

        assertEquals("RESOLVED_A", resolved.getStatus(), "status should be upper-cased and stored");
        assertEquals(1L, resolved.getResolutionFactId(), "winner should be recorded");
        assertEquals(
                0, ConflictService.RESOLVED_CONFIDENCE.compareTo(winner.getConfidence()), "winner should be promoted");
        assertEquals("CONFIRMED", winner.getVerificationStatus(), "winner should be confirmed");
        assertEquals(LocalDate.of(2026, 11, 23), loser.getValidTo(), "loser should be closed, not deleted");
        assertEquals(1L, loser.getSupersededBy(), "loser should point at the winner");
    }

    @Test
    @DisplayName("should reject an unknown conflict or resolution")
    void shouldRejectBadResolution() {
        when(conflictRepository.findById(anyLong())).thenReturn(Optional.empty());
        assertThrows(
                IllegalArgumentException.class,
                () -> service.resolve(9L, "RESOLVED_A", null),
                "unknown conflict must be rejected");

        ClaimConflict conflict = new ClaimConflict();
        when(conflictRepository.findById(eq(1L))).thenReturn(Optional.of(conflict));
        assertThrows(
                IllegalArgumentException.class,
                () -> service.resolve(1L, "WHATEVER", null),
                "unknown resolution must be rejected");
    }

    @Test
    @DisplayName("should treat unbounded validity as overlapping")
    void shouldCompareValidity() {
        Fact a = fact(1L, 7L, 3L, "x");
        Fact b = fact(2L, 7L, 9L, "y");
        assertTrue(ConflictService.temporallyOverlaps(a, b), "both unbounded means overlap");

        a.setValidFrom(LocalDate.of(2020, 1, 1));
        a.setValidTo(LocalDate.of(2021, 1, 1));
        b.setValidFrom(LocalDate.of(2022, 1, 1));
        assertFalse(ConflictService.temporallyOverlaps(a, b), "separated periods do not overlap");
    }
}
