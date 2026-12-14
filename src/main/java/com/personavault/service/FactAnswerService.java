/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.service;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.personavault.entity.Document;
import com.personavault.entity.Fact;
import com.personavault.repository.DocumentRepository;
import com.personavault.repository.FactRepository;

import lombok.extern.slf4j.Slf4j;

/**
 * Answers exact-value questions straight from the fact table, with no model (ADR-023).
 *
 * <p>This is the top rung of the ladder: "when does my policy expire" needs a date that is
 * already stored, cited and scored. Embedding the question, retrieving chunks and asking a
 * model to read the date out of prose would be slower and could get it wrong.
 *
 * <p>The answer is assembled, not generated: a sentence from the fact key, the formatted
 * value, its confidence (hedged when low, ADR-021) and its footnote. Anything this cannot
 * answer confidently returns empty, and the caller escalates to the wiki page or to search.
 */
@Slf4j
@Service
public class FactAnswerService {

    /** Question wording mapped to the fact it is asking about, most specific first. */
    private static final Map<String, String> KEYWORDS = keywordMap();

    private final WikiQueryService wikiQueryService;
    private final FactRepository factRepository;
    private final DocumentRepository documentRepository;

    /**
     * Constructor injection.
     *
     * @param wikiQueryService resolves the question to an entity page
     * @param factRepository reads the current fact
     * @param documentRepository supplies the source file name for the citation
     */
    public FactAnswerService(
            WikiQueryService wikiQueryService, FactRepository factRepository, DocumentRepository documentRepository) {
        this.wikiQueryService = wikiQueryService;
        this.factRepository = factRepository;
        this.documentRepository = documentRepository;
    }

    /**
     * Answers an exact-value question from stored facts.
     *
     * @param question the user's question
     * @return the rendered answer, or empty when no single current fact matches
     */
    @Transactional(readOnly = true)
    public Optional<FactAnswer> answer(String question) {
        Optional<String> factKey = factKeyFor(question);
        if (factKey.isEmpty()) {
            return Optional.empty();
        }
        Optional<WikiPageContext> page = wikiQueryService.findPage(question);
        if (page.isEmpty() || page.get().entityId() == null) {
            return Optional.empty();
        }
        List<Fact> facts = factRepository.findByEntityIdAndFactKeyAndValidToIsNull(
                page.get().entityId(), factKey.get());
        Optional<Fact> best = facts.stream()
                .filter(fact -> !WikiMarkdownRenderer.isStale(fact))
                .max(Comparator.comparing(Fact::getConfidence, Comparator.nullsFirst(Comparator.naturalOrder())));
        if (best.isEmpty()) {
            return Optional.empty();
        }
        Fact fact = best.get();
        String text = render(page.get().title(), fact);
        log.info("Answered '{}' from fact {} ({}) with no model call", question, fact.getId(), fact.getFactKey());
        return Optional.of(
                new FactAnswer(text, page.get().slug(), page.get().title(), fact.getFactKey(), fact.getId()));
    }

    /**
     * Maps a question to the fact key it asks about.
     *
     * @param question the user's question
     * @return the fact key, or empty when the question is not about a known single value
     */
    static Optional<String> factKeyFor(String question) {
        if (question == null || question.isBlank()) {
            return Optional.empty();
        }
        String normalised = question.toLowerCase(Locale.ROOT);
        return KEYWORDS.entrySet().stream()
                .filter(entry -> normalised.contains(entry.getKey()))
                .map(Map.Entry::getValue)
                .findFirst();
    }

    // Renders one fact as a sentence plus confidence and citation.
    private String render(String title, Fact fact) {
        String value = FactFormatter.value(fact);
        String sentence = sentenceFor(fact.getFactKey(), title, value);
        String hedge = FactFormatter.isHedged(fact.getConfidence()) ? "Likely: " : "";
        return hedge
                + sentence
                + " ("
                + FactFormatter.confidence(fact.getConfidence())
                + " confidence, from "
                + sourceName(fact.getSourceDocId())
                + ") [^f:"
                + fact.getId()
                + "]";
    }

    private static String sentenceFor(String factKey, String title, String value) {
        return switch (factKey) {
            case "expiryDate" -> title + " expires on " + value + ".";
            case "maturityDate" -> title + " matures on " + value + ".";
            case "effectiveDate" -> title + " started on " + value + ".";
            case "annualPremium" -> "The annual premium for " + title + " is " + value + ".";
            case "sumInsured" -> "The sum insured for " + title + " is " + value + ".";
            case "policyNumber" -> "The policy number is " + value + ".";
            case "insurerName" -> title + " is issued by " + value + ".";
            case "policyType" -> title + " is a " + value + " policy.";
            default -> FactFormatter.humanize(factKey) + " for " + title + ": " + value + ".";
        };
    }

    private String sourceName(Long documentId) {
        if (documentId == null) {
            return "an unknown document";
        }
        return documentRepository
                .findById(documentId)
                .map(Document::getFileName)
                .orElse("document #" + documentId);
    }

    // Ordered: longer, more specific phrases must win ("policy number" before "policy").
    private static Map<String, String> keywordMap() {
        Map<String, String> keywords = new LinkedHashMap<>();
        keywords.put("policy number", "policyNumber");
        keywords.put("sum insured", "sumInsured");
        keywords.put("insured amount", "sumInsured");
        keywords.put("coverage", "sumInsured");
        keywords.put("maturity", "maturityDate");
        keywords.put("premium", "annualPremium");
        keywords.put("insurer", "insurerName");
        keywords.put("expir", "expiryDate");
        keywords.put("renew", "expiryDate");
        keywords.put("due date", "expiryDate");
        keywords.put("effective", "effectiveDate");
        return keywords;
    }
}
