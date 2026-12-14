/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.service;

import java.util.Objects;
import java.util.Optional;

/**
 * What the chat path should do with one question: which tier, and the material it needs.
 *
 * <p>Exactly one of {@code factAnswer} and {@code page} is set when a tier answered from the
 * vault; both are null when the plan escalates to document search.
 *
 * @param decision the router's verdict
 * @param page the compiled page to answer from, when the wiki tier will answer
 * @param factAnswer the ready-made answer, when the fact tier can answer without a model
 */
public record AnswerPlan(RoutingDecision decision, WikiPageContext page, FactAnswer factAnswer) {

    /**
     * Rejects a missing decision; the payload fields are optional by design.
     */
    public AnswerPlan {
        Objects.requireNonNull(decision, "decision is required");
    }

    /**
     * The page to answer from, when the wiki tier was selected.
     *
     * @return the page, or empty when this plan does not use one
     */
    public Optional<WikiPageContext> wikiPage() {
        return Optional.ofNullable(page);
    }

    /**
     * The templated answer, when the fact tier can answer without a model call.
     *
     * @return the answer, or empty when a model is needed
     */
    public Optional<FactAnswer> templated() {
        return Optional.ofNullable(factAnswer);
    }

    /**
     * True when a stored fact answers this question outright.
     *
     * @return true when a templated answer is attached
     */
    public boolean answersFromFacts() {
        return factAnswer != null;
    }

    /**
     * True when a compiled page is passed to the model to answer from.
     *
     * @return true when a wiki page is attached
     */
    public boolean answersFromWiki() {
        return page != null;
    }
}
