/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.service;

import java.util.Optional;

import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

/**
 * Turns a question into an {@link AnswerPlan}: route it, then attach what can answer it.
 *
 * <p>Implements the escalation ladder from ADR-016 as a single, testable decision, so the
 * controller does no thinking of its own:
 * <ol>
 *   <li>An exact-value intent tries the fact table first — one indexed read, no model, and
 *       the value cannot be misread out of prose.</li>
 *   <li>A synthesis intent, or a fact intent with no matching stored value, uses the
 *       compiled wiki page, which carries the narrative and the history.</li>
 *   <li>Anything else, or no page, escalates to RAG — the behaviour before the vault
 *       existed, which is the safe floor.</li>
 * </ol>
 */
@Slf4j
@Service
public class AnswerService {

    private final AnswerRouterService router;
    private final FactAnswerService factAnswerService;
    private final WikiQueryService wikiQueryService;

    /**
     * Constructor injection.
     *
     * @param router classifies the question's intent
     * @param factAnswerService renders answers from stored facts
     * @param wikiQueryService finds the page that can answer it
     */
    public AnswerService(
            AnswerRouterService router, FactAnswerService factAnswerService, WikiQueryService wikiQueryService) {
        this.router = router;
        this.factAnswerService = factAnswerService;
        this.wikiQueryService = wikiQueryService;
    }

    /**
     * Plans how to answer a question.
     *
     * @param question the user's question
     * @return the tier to use and the material to answer with
     */
    public AnswerPlan plan(String question) {
        RoutingDecision decision = router.route(question);
        if (decision.tier() == AnswerTier.RAG) {
            log.debug("Routing: RAG ({})", decision.reason());
            return new AnswerPlan(decision, null, null);
        }
        if (decision.tier() == AnswerTier.FACT) {
            Optional<FactAnswer> answer = factAnswerService.answer(question);
            if (answer.isPresent()) {
                log.info(
                        "Routing: FACT answered without a model (fact {})",
                        answer.get().factId());
                return new AnswerPlan(decision, null, answer.get());
            }
            log.debug("Fact tier had no matching stored value; trying the wiki page");
        }
        return wikiQueryService
                .findPage(question)
                .map(page -> {
                    log.info("Routing: {} from wiki page '{}'", decision.tier(), page.slug());
                    return new AnswerPlan(decision, page, null);
                })
                .orElseGet(() -> {
                    RoutingDecision escalated = new RoutingDecision(
                            AnswerTier.RAG, decision.reason() + "; no wiki page matched, escalated to document search");
                    log.debug("Routing: RAG ({})", escalated.reason());
                    return new AnswerPlan(escalated, null, null);
                });
    }
}
