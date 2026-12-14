/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.personavault.entity.Document;
import com.personavault.entity.Fact;
import com.personavault.repository.DocumentRepository;
import com.personavault.repository.FactRepository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("FactAnswerService")
class FactAnswerServiceTest {

    private static final WikiPageContext PAGE = new WikiPageContext("policy-hp-1", "HP-1", "# HP-1\n", 7L);

    @Mock
    private WikiQueryService wikiQueryService;

    @Mock
    private FactRepository factRepository;

    @Mock
    private DocumentRepository documentRepository;

    private FactAnswerService service;

    @BeforeEach
    void setUp() {
        service = new FactAnswerService(wikiQueryService, factRepository, documentRepository);
    }

    private static Fact expiry(BigDecimal confidence) {
        Fact fact = new Fact();
        ReflectionTestUtils.setField(fact, "id", 43L);
        fact.setEntityId(7L);
        fact.setFactKey("expiryDate");
        fact.setValueType("DATE");
        fact.setValueDate(LocalDate.of(2026, 3, 14));
        fact.setSourceDocId(3L);
        fact.setConfidence(confidence);
        fact.setVerificationStatus("EXTRACTED");
        fact.setFirstSeenAt(Instant.parse("2026-11-20T00:00:00Z"));
        return fact;
    }

    private static Document document() {
        Document document = new Document();
        ReflectionTestUtils.setField(document, "id", 3L);
        document.setFileName("policy_hdfc.pdf");
        return document;
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "'When does my policy expire?', expiryDate",
        "'when does my car insurance renew', expiryDate",
        "'What is my policy number?', policyNumber",
        "'What is my sum insured?', sumInsured",
        "'what is the insured amount', sumInsured",
        "'When is the maturity date?', maturityDate",
        "'How much is my premium?', annualPremium",
        "'Who is the insurer?', insurerName"
    })
    @DisplayName("should map question wording to the fact it asks about")
    void shouldMapQuestionToFactKey(String question, String expected) {
        assertEquals(Optional.of(expected), FactAnswerService.factKeyFor(question), "question: " + question);
    }

    @Test
    @DisplayName("should return no fact key for an unrelated or blank question")
    void shouldNotMapUnrelatedQuestion() {
        assertTrue(FactAnswerService.factKeyFor("what are the exclusions").isEmpty(), "unrelated question");
        assertTrue(FactAnswerService.factKeyFor("  ").isEmpty(), "blank question");
        assertTrue(FactAnswerService.factKeyFor(null).isEmpty(), "null question");
    }

    @Test
    @DisplayName("should render a stored fact with its confidence and source")
    void shouldAnswerFromStoredFact() {
        when(wikiQueryService.findPage(anyString())).thenReturn(Optional.of(PAGE));
        when(factRepository.findByEntityIdAndFactKeyAndValidToIsNull(7L, "expiryDate"))
                .thenReturn(List.of(expiry(new BigDecimal("0.95"))));
        when(documentRepository.findById(3L)).thenReturn(Optional.of(document()));

        FactAnswer answer = service.answer("When does my policy expire?").orElseThrow();

        assertTrue(answer.text().startsWith("HP-1 expires on 2026-03-14."), answer.text());
        assertTrue(answer.text().contains("95% confidence"), answer.text());
        assertTrue(answer.text().contains("policy_hdfc.pdf"), answer.text());
        assertTrue(answer.text().contains("[^f:43]"), answer.text());
        assertEquals("policy-hp-1", answer.slug(), "citation slug");
        assertEquals(43L, answer.factId(), "citation fact id");
    }

    @Test
    @DisplayName("should hedge a low-confidence value")
    void shouldHedgeLowConfidence() {
        when(wikiQueryService.findPage(anyString())).thenReturn(Optional.of(PAGE));
        when(factRepository.findByEntityIdAndFactKeyAndValidToIsNull(7L, "expiryDate"))
                .thenReturn(List.of(expiry(new BigDecimal("0.40"))));
        when(documentRepository.findById(3L)).thenReturn(Optional.of(document()));

        String text =
                service.answer("When does my policy expire?").orElseThrow().text();

        assertTrue(text.startsWith("Likely: "), text);
    }

    @Test
    @DisplayName("should pick the most confident of several open values")
    void shouldPreferHighestConfidence() {
        Fact weak = expiry(new BigDecimal("0.50"));
        Fact strong = expiry(new BigDecimal("0.95"));
        ReflectionTestUtils.setField(strong, "id", 44L);
        when(wikiQueryService.findPage(anyString())).thenReturn(Optional.of(PAGE));
        when(factRepository.findByEntityIdAndFactKeyAndValidToIsNull(7L, "expiryDate"))
                .thenReturn(List.of(weak, strong));
        when(documentRepository.findById(3L)).thenReturn(Optional.of(document()));

        assertEquals(
                44L, service.answer("When does my policy expire?").orElseThrow().factId(), "wrong fact chosen");
    }

    @Test
    @DisplayName("should not answer from a stale fact")
    void shouldIgnoreStaleFact() {
        Fact stale = expiry(new BigDecimal("0.95"));
        stale.setVerificationStatus("STALE");
        when(wikiQueryService.findPage(anyString())).thenReturn(Optional.of(PAGE));
        when(factRepository.findByEntityIdAndFactKeyAndValidToIsNull(7L, "expiryDate"))
                .thenReturn(List.of(stale));

        assertTrue(service.answer("When does my policy expire?").isEmpty(), "deleted evidence cannot answer");
    }

    @Test
    @DisplayName("should return empty when the question matches no stored fact")
    void shouldReturnEmptyWhenNoFact() {
        when(wikiQueryService.findPage(anyString())).thenReturn(Optional.of(PAGE));
        when(factRepository.findByEntityIdAndFactKeyAndValidToIsNull(eq(7L), anyString()))
                .thenReturn(List.of());

        assertTrue(service.answer("When does my policy expire?").isEmpty(), "no fact means escalate");
    }

    @Test
    @DisplayName("should return empty when no page or no entity is found")
    void shouldReturnEmptyWithoutPageOrEntity() {
        when(wikiQueryService.findPage(anyString())).thenReturn(Optional.empty());
        assertTrue(service.answer("When does my policy expire?").isEmpty(), "no page");

        when(wikiQueryService.findPage(anyString()))
                .thenReturn(Optional.of(new WikiPageContext("topic-insurance", "Insurance", "# x\n", null)));
        assertTrue(service.answer("When does my policy expire?").isEmpty(), "page without an entity");
        verify(factRepository, never()).findByEntityIdAndFactKeyAndValidToIsNull(anyLong(), anyString());
        verify(documentRepository, never()).findById(anyLong());
    }

    @Test
    @DisplayName("should fall back to an unknown-document citation when the document is gone")
    void shouldHandleMissingDocument() {
        Fact fact = expiry(new BigDecimal("0.95"));
        fact.setSourceDocId(null);
        when(wikiQueryService.findPage(anyString())).thenReturn(Optional.of(PAGE));
        when(factRepository.findByEntityIdAndFactKeyAndValidToIsNull(7L, "expiryDate"))
                .thenReturn(List.of(fact));

        assertTrue(
                service.answer("When does my policy expire?")
                        .orElseThrow()
                        .text()
                        .contains("an unknown document"),
                "missing provenance should be stated, not hidden");
        verify(documentRepository, never()).findById(any());
    }

    @Test
    @DisplayName("should name the document id when the row is missing")
    void shouldNameDocumentIdWhenLookupFails() {
        when(wikiQueryService.findPage(anyString())).thenReturn(Optional.of(PAGE));
        when(factRepository.findByEntityIdAndFactKeyAndValidToIsNull(7L, "expiryDate"))
                .thenReturn(List.of(expiry(new BigDecimal("0.95"))));
        when(documentRepository.findById(3L)).thenReturn(Optional.empty());

        assertTrue(
                service.answer("When does my policy expire?")
                        .orElseThrow()
                        .text()
                        .contains("document #3"),
                "should fall back to the id");
    }

    @Test
    @DisplayName("should phrase money and maturity answers in domain terms")
    void shouldPhraseByFactKey() {
        Fact premium = expiry(new BigDecimal("0.95"));
        premium.setFactKey("annualPremium");
        premium.setValueType("MONEY");
        premium.setValueNum(new BigDecimal("120000"));
        premium.setCurrency("INR");
        when(wikiQueryService.findPage(anyString())).thenReturn(Optional.of(PAGE));
        when(factRepository.findByEntityIdAndFactKeyAndValidToIsNull(7L, "annualPremium"))
                .thenReturn(List.of(premium));
        when(documentRepository.findById(3L)).thenReturn(Optional.of(document()));

        String text = service.answer("How much is my premium?").orElseThrow().text();

        assertTrue(text.contains("The annual premium for HP-1 is INR 1,20,000."), text);
        assertFalse(text.contains("Likely:"), "a 95% value should not be hedged");
    }
}
