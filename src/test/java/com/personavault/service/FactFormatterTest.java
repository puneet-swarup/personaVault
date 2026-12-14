/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.personavault.entity.Fact;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("FactFormatter")
class FactFormatterTest {

    private static Fact fact(String valueType) {
        Fact fact = new Fact();
        ReflectionTestUtils.setField(fact, "id", 1L);
        fact.setValueType(valueType);
        fact.setConfidence(new BigDecimal("0.95"));
        return fact;
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "999, '999'",
        "1200, '1,200'",
        "120000, '1,20,000'",
        "1200000, '12,00,000'",
        "120000000, '12,00,00,000'",
        "120000.50, '1,20,000.5'",
        "-50000, '-50,000'"
    })
    @DisplayName("should group digits the Indian way")
    void shouldGroupIndians(String input, String expected) {
        assertEquals(expected, FactFormatter.indianGrouping(new BigDecimal(input)), "input: " + input);
    }

    @Test
    @DisplayName("should format money with its currency")
    void shouldFormatMoney() {
        Fact money = fact("MONEY");
        money.setValueNum(new BigDecimal("120000"));
        money.setCurrency("INR");
        assertEquals("INR 1,20,000", FactFormatter.value(money), "money formatting");

        money.setCurrency(null);
        assertEquals("1,20,000", FactFormatter.value(money), "currency is optional");
    }

    @Test
    @DisplayName("should fall back to text when a numeric value is missing")
    void shouldFallBackToText() {
        Fact money = fact("MONEY");
        money.setValueText("as stated");
        assertEquals("as stated", FactFormatter.value(money), "text fallback");

        Fact number = fact("NUMBER");
        number.setValueNum(new BigDecimal("24000.00"));
        assertEquals("24000", FactFormatter.value(number), "trailing zeros are dropped");
    }

    @Test
    @DisplayName("should format dates as ISO-8601")
    void shouldFormatDates() {
        Fact date = fact("DATE");
        date.setValueDate(LocalDate.of(2026, 3, 14));
        assertEquals("2026-03-14", FactFormatter.value(date), "date formatting");

        date.setValueDate(null);
        date.setValueText("14/03/2026");
        assertEquals("14/03/2026", FactFormatter.value(date), "text fallback for dates");
    }

    @Test
    @DisplayName("should describe an entity reference without a link")
    void shouldFormatEntityReference() {
        Fact reference = fact("ENTITY_REF");
        reference.setValueEntityId(9L);
        assertEquals("entity #9", FactFormatter.value(reference), "reference formatting");
    }

    @Test
    @DisplayName("should render confidence as a percentage")
    void shouldFormatConfidence() {
        assertEquals("95%", FactFormatter.confidence(new BigDecimal("0.95")), "whole percent");
        assertEquals("unknown", FactFormatter.confidence(null), "missing confidence");
        assertTrue(FactFormatter.isHedged(new BigDecimal("0.59")), "below the threshold is hedged");
        assertFalse(FactFormatter.isHedged(new BigDecimal("0.60")), "at the threshold is not hedged");
        assertTrue(FactFormatter.isHedged(null), "unknown confidence is hedged");
    }

    @Test
    @DisplayName("should humanize camelCase keys")
    void shouldHumanize() {
        assertEquals("Expiry date", FactFormatter.humanize("expiryDate"), "camelCase");
        assertEquals("Sum insured", FactFormatter.humanize("sumInsured"), "camelCase");
        assertEquals("Policy number", FactFormatter.humanize("policy_number"), "snake_case");
        assertEquals("Value", FactFormatter.humanize(null), "missing key");
        assertEquals("Value", FactFormatter.humanize("  "), "blank key");
    }

    @Test
    @DisplayName("should describe validity periods for history lines")
    void shouldDescribePeriod() {
        Fact fact = fact("STRING");
        fact.setValidFrom(LocalDate.of(2024, 4, 1));
        fact.setValidTo(LocalDate.of(2025, 3, 31));
        assertEquals("2024-04-01 to 2025-03-31", FactFormatter.period(fact), "bounded period");

        fact.setValidTo(null);
        assertEquals("from 2024-04-01", FactFormatter.period(fact), "open-ended from");

        fact.setValidFrom(null);
        fact.setValidTo(LocalDate.of(2025, 3, 31));
        assertEquals("until 2025-03-31", FactFormatter.period(fact), "bounded end only");

        fact.setValidTo(null);
        assertEquals("validity unknown", FactFormatter.period(fact), "no bounds and no timestamp");

        fact.setFirstSeenAt(Instant.parse("2026-11-20T10:00:00Z"));
        assertEquals("recorded 2026-11-20T00:00:00Z", FactFormatter.period(fact), "falls back to first seen");
    }
}
