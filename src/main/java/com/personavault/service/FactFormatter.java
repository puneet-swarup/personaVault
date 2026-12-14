/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.personavault.entity.Fact;

/**
 * Formats fact values for humans, in one place.
 *
 * <p>Both the wiki renderer and the templated fact answers need the same money, date and
 * confidence formatting; keeping it here means a page and a chat answer can never
 * disagree about how a value is written.
 */
public final class FactFormatter {

    /** Below this confidence an answer is visibly hedged (ADR-021). */
    public static final BigDecimal HEDGE_THRESHOLD = new BigDecimal("0.60");

    private FactFormatter() {
        // Utility class.
    }

    /**
     * Formats a fact value by its value type.
     *
     * @param fact the fact to format
     * @return display text, never null
     */
    public static String value(Fact fact) {
        String type = fact.getValueType() == null ? "" : fact.getValueType();
        return switch (type) {
            case "MONEY" -> money(fact);
            case "DATE" -> date(fact);
            case "NUMBER" -> number(fact);
            case "ENTITY_REF" -> "entity #" + fact.getValueEntityId();
            default -> fact.getValueText() == null ? "" : fact.getValueText();
        };
    }

    /**
     * Formats a money value with Indian digit grouping and its currency.
     *
     * @param fact the fact to format
     * @return text such as {@code INR 1,20,000}
     */
    public static String money(Fact fact) {
        if (fact.getValueNum() == null) {
            return fact.getValueText() == null ? "" : fact.getValueText();
        }
        String grouped = indianGrouping(fact.getValueNum());
        return fact.getCurrency() == null ? grouped : fact.getCurrency() + " " + grouped;
    }

    /**
     * Formats a date value as ISO-8601.
     *
     * @param fact the fact to format
     * @return text such as {@code 2026-03-14}
     */
    public static String date(Fact fact) {
        LocalDate value = fact.getValueDate();
        if (value != null) {
            return value.toString();
        }
        return fact.getValueText() == null ? "" : fact.getValueText();
    }

    /**
     * Formats a numeric value without trailing zeros.
     *
     * @param fact the fact to format
     * @return text such as {@code 24000}
     */
    public static String number(Fact fact) {
        if (fact.getValueNum() == null) {
            return fact.getValueText() == null ? "" : fact.getValueText();
        }
        return fact.getValueNum().stripTrailingZeros().toPlainString();
    }

    /**
     * Groups a number the Indian way: the last three digits, then pairs.
     *
     * <p>Computed here rather than taken from a {@link java.text.NumberFormat} because the
     * JDK renders {@code en-IN} with Western grouping, which would print {@code 120,000}
     * where an Indian reader expects {@code 1,20,000}.
     *
     * @param amount the value to format
     * @return grouped digits such as {@code 12,00,000} or {@code 1,20,000.50}
     */
    public static String indianGrouping(BigDecimal amount) {
        BigDecimal trimmed = amount.stripTrailingZeros();
        if (trimmed.scale() < 0) {
            trimmed = trimmed.setScale(0);
        }
        String plain = trimmed.toPlainString();
        int dot = plain.indexOf('.');
        String integerPart = dot < 0 ? plain : plain.substring(0, dot);
        String fraction = dot < 0 ? "" : plain.substring(dot);
        boolean negative = integerPart.startsWith("-");
        if (negative) {
            integerPart = integerPart.substring(1);
        }
        String grouped = integerPart.length() <= 3 ? integerPart : groupIndian(integerPart);
        return (negative ? "-" : "") + grouped + fraction;
    }

    private static String groupIndian(String digits) {
        String tail = digits.substring(digits.length() - 3);
        String head = digits.substring(0, digits.length() - 3);
        List<String> groups = new ArrayList<>();
        for (int end = head.length(); end > 0; end -= 2) {
            groups.add(0, head.substring(Math.max(0, end - 2), end));
        }
        return String.join(",", groups) + "," + tail;
    }

    /**
     * Renders a confidence score as a whole percentage.
     *
     * @param confidence the stored 0.00-1.00 score, may be null
     * @return text such as {@code 95%}, or {@code unknown}
     */
    public static String confidence(BigDecimal confidence) {
        if (confidence == null) {
            return "unknown";
        }
        return Math.round(confidence.doubleValue() * 100) + "%";
    }

    /**
     * True when a value is weak enough to hedge in prose (ADR-021).
     *
     * @param confidence the stored score, may be null
     * @return true when the score is missing or below the hedge threshold
     */
    public static boolean isHedged(BigDecimal confidence) {
        return confidence == null || confidence.compareTo(HEDGE_THRESHOLD) < 0;
    }

    /**
     * Turns a camelCase fact key into a human label.
     *
     * @param key fact key such as {@code expiryDate}
     * @return label such as {@code Expiry date}
     */
    public static String humanize(String key) {
        if (key == null || key.isBlank()) {
            return "Value";
        }
        String spaced =
                key.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replace('_', ' ').trim();
        String lower = spaced.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    /**
     * Describes when a fact was true, for a history line.
     *
     * @param fact the fact to describe
     * @return text such as {@code 2024-04-01 to 2025-03-31}
     */
    public static String period(Fact fact) {
        LocalDate from = fact.getValidFrom();
        LocalDate to = fact.getValidTo();
        if (from != null && to != null) {
            return from + " to " + to;
        }
        if (from != null) {
            return "from " + from;
        }
        if (to != null) {
            return "until " + to;
        }
        return fact.getFirstSeenAt() == null
                ? "validity unknown"
                : "recorded " + fact.getFirstSeenAt().truncatedTo(ChronoUnit.DAYS);
    }
}
