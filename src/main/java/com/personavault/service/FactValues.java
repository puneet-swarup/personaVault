/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.service;

import java.math.BigDecimal;
import java.time.LocalDate;

import com.personavault.entity.Fact;

/**
 * Canonical string forms of fact values, used to decide whether two facts agree.
 *
 * <p>Comparison has to be type-aware: {@code 24000} and {@code 24000.00} are the same
 * money value, and a date must compare by day rather than by string. Doing this in one
 * place keeps detection (ADR-020) and ingestion from disagreeing about equality.
 */
public final class FactValues {

    private FactValues() {
        // Utility class.
    }

    /**
     * The canonical form of a stored fact's value.
     *
     * @param fact the fact to read
     * @return comparable text, never null
     */
    public static String canonical(Fact fact) {
        String type = fact.getValueType() == null ? "" : fact.getValueType();
        return switch (type) {
            case "MONEY", "NUMBER" -> num(fact.getValueNum());
            case "DATE" ->
                fact.getValueDate() == null ? "" : fact.getValueDate().toString();
            default -> fact.getValueText() == null ? "" : fact.getValueText();
        };
    }

    /**
     * The canonical form of a value about to be stored.
     *
     * @param valueType STRING, MONEY, NUMBER, DATE, BOOLEAN or ENTITY_REF
     * @param text the text value, when the type uses one
     * @param num the numeric value, when the type uses one
     * @param date the date value, when the type uses one
     * @return comparable text, never null
     */
    public static String candidate(String valueType, String text, BigDecimal num, LocalDate date) {
        return switch (valueType) {
            case "MONEY", "NUMBER" -> num(num);
            case "DATE" -> date == null ? "" : date.toString();
            default -> text == null ? "" : text;
        };
    }

    private static String num(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }
}
