/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.personavault.entity.Fact;

/**
 * Renders one wiki page as markdown with YAML frontmatter (ADR-022).
 *
 * <p>The renderer is deliberately deterministic and free of LLM calls: given the same
 * facts it emits the same bytes. That is what makes the provenance rule checkable —
 * every claim line carries a {@code [^f:<factId>]} marker, and
 * {@link WikiPageValidator} rejects a page where one is missing.
 *
 * <p>What a page contains: current values, the history of values that changed over time
 * (ADR-019), links to related entities, and footnotes back to source documents (ADR-021).
 * Facts marked {@code STALE} — evidence deleted, per ADR-026 — are not rendered at all: a
 * page must not keep stating a value whose source is gone.
 */
public class WikiMarkdownRenderer {

    /** Fact value type that points at another entity (ADR-017). */
    private static final String ENTITY_REF = "ENTITY_REF";

    /** Verification status for a fact whose only source was deleted (ADR-026). */
    static final String STALE = "STALE";

    private static final Comparator<Fact> FACT_ORDER = Comparator.comparing(
                    Fact::getFactKey, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Fact::getValidFrom, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Fact::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    private static final Comparator<Fact> BY_ID =
            Comparator.comparing(Fact::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    /**
     * Renders a page.
     *
     * @param model the facts, links and metadata to draw
     * @return markdown ending in a newline, with LF line endings
     */
    public String render(WikiRenderModel model) {
        List<Fact> sorted = new ArrayList<>(model.facts());
        sorted.sort(FACT_ORDER);
        List<Fact> live = sorted.stream().filter(fact -> !isStale(fact)).toList();
        boolean lostEvidence = live.isEmpty() && !sorted.isEmpty();
        List<Fact> current =
                live.stream().filter(WikiMarkdownRenderer::isCurrent).toList();
        List<Fact> historical = live.stream().filter(fact -> !isCurrent(fact)).toList();

        StringBuilder out = new StringBuilder();
        appendFrontmatter(out, model, live);
        out.append("# ").append(model.title()).append("\n\n");
        if (lostEvidence) {
            out.append("_No current facts: every source for this entity was deleted._\n\n");
        }
        appendFacts(out, current, model.entityLinks());
        if (!historical.isEmpty()) {
            appendHistory(out, historical, model.entityLinks());
        }
        appendLinks(out, current, model.entityLinks());
        appendFootnotes(out, live, model.sourceNames());
        return out.toString();
    }

    /**
     * True when a fact's evidence was deleted (ADR-026).
     *
     * @param fact the fact to test
     * @return true when the fact is marked stale
     */
    static boolean isStale(Fact fact) {
        return STALE.equals(fact.getVerificationStatus());
    }

    /**
     * True when a fact is the value in force today.
     *
     * @param fact the fact to test
     * @return true when the fact is open-ended and not stale
     */
    static boolean isCurrent(Fact fact) {
        return fact.getValidTo() == null && !isStale(fact);
    }

    /**
     * True when any current value is too weak to present without a warning (ADR-021).
     *
     * @param facts facts to inspect
     * @return true when a current fact is missing confidence or is disputed
     */
    public static boolean needsReview(List<Fact> facts) {
        return facts.stream()
                .filter(WikiMarkdownRenderer::isCurrent)
                .anyMatch(fact -> FactFormatter.isHedged(fact.getConfidence()));
    }

    private void appendFrontmatter(StringBuilder out, WikiRenderModel model, List<Fact> facts) {
        out.append("---\n");
        out.append("slug: ").append(model.slug()).append('\n');
        out.append("type: ").append(model.pageType().folder()).append('\n');
        if (model.entityRef() != null) {
            out.append("entity: \"").append(model.entityRef()).append("\"\n");
        }
        Instant compiledAt = model.compiledAt().truncatedTo(ChronoUnit.SECONDS);
        out.append("lastCompiledAt: ").append(compiledAt).append('\n');
        out.append("needsReview: ").append(model.needsReview()).append('\n');
        out.append("version: ").append(model.version()).append('\n');
        out.append("sourceRefs: ").append(sourceRefs(facts)).append('\n');
        out.append("factRefs: ").append(factRefs(facts)).append('\n');
        out.append("---\n\n");
    }

    private void appendFacts(StringBuilder out, List<Fact> current, Map<Long, WikiRenderModel.WikiLink> links) {
        out.append("## Facts\n\n");
        if (current.isEmpty()) {
            out.append("_No facts recorded yet._\n\n");
            return;
        }
        out.append("| Field | Value | Confidence |\n");
        out.append("| --- | --- | --- |\n");
        for (Fact fact : current) {
            out.append("| ")
                    .append(FactFormatter.humanize(fact.getFactKey()))
                    .append(" | ")
                    .append(valueOf(fact, links))
                    .append(" [^f:")
                    .append(fact.getId())
                    .append("] | ")
                    .append(FactFormatter.confidence(fact.getConfidence()))
                    .append(" |\n");
        }
        out.append('\n');
    }

    private void appendHistory(StringBuilder out, List<Fact> historical, Map<Long, WikiRenderModel.WikiLink> links) {
        out.append("## History\n\n");
        for (Fact fact : historical) {
            out.append("- ")
                    .append(FactFormatter.humanize(fact.getFactKey()))
                    .append(": ")
                    .append(valueOf(fact, links))
                    .append(" (")
                    .append(FactFormatter.period(fact))
                    .append(") [^f:")
                    .append(fact.getId())
                    .append("]\n");
        }
        out.append('\n');
    }

    private void appendLinks(StringBuilder out, List<Fact> current, Map<Long, WikiRenderModel.WikiLink> links) {
        List<Fact> references =
                current.stream().filter(fact -> fact.getValueEntityId() != null).toList();
        if (references.isEmpty()) {
            return;
        }
        out.append("## Links\n\n");
        for (Fact fact : references) {
            WikiRenderModel.WikiLink link = links.get(fact.getValueEntityId());
            String target = link != null ? link.slug() : "entity-" + fact.getValueEntityId();
            String label = link != null ? link.label() : "entity #" + fact.getValueEntityId();
            out.append("- ")
                    .append(FactFormatter.humanize(fact.getFactKey()))
                    .append(": [[")
                    .append(target)
                    .append("|")
                    .append(label)
                    .append("]]\n");
        }
        out.append('\n');
    }

    private void appendFootnotes(StringBuilder out, List<Fact> facts, Map<Long, String> sourceNames) {
        if (facts.isEmpty()) {
            return;
        }
        out.append("## Sources\n\n");
        List<Fact> ordered = new ArrayList<>(facts);
        ordered.sort(BY_ID);
        for (Fact fact : ordered) {
            out.append("[^f:").append(fact.getId()).append("]: from ");
            String name = sourceNames.get(fact.getSourceDocId());
            out.append(name != null ? name : "document #" + fact.getSourceDocId());
            if (fact.getSourcePage() != null) {
                out.append(", page ").append(fact.getSourcePage());
            }
            out.append('\n');
        }
    }

    /**
     * Formats a fact value for display, resolving entity references to wikilinks.
     *
     * @param fact the fact whose value is being drawn
     * @param links resolved entity links, used for reference values
     * @return display text, never null
     */
    String valueOf(Fact fact, Map<Long, WikiRenderModel.WikiLink> links) {
        String raw;
        if (ENTITY_REF.equals(fact.getValueType())) {
            WikiRenderModel.WikiLink link = links.get(fact.getValueEntityId());
            raw = link != null ? "[[" + link.slug() + "|" + link.label() + "]]" : "entity #" + fact.getValueEntityId();
        } else {
            raw = FactFormatter.value(fact);
        }
        // A pipe inside a table cell would split the row, so escape it.
        return raw.replace("|", "\\|");
    }

    private static String sourceRefs(List<Fact> facts) {
        List<String> refs = facts.stream()
                .map(Fact::getSourceDocId)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .map(id -> "doc:" + id)
                .toList();
        return "[" + String.join(", ", refs) + "]";
    }

    private static String factRefs(List<Fact> facts) {
        List<String> refs = facts.stream()
                .map(Fact::getId)
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .map(id -> "fact:" + id)
                .toList();
        return "[" + String.join(", ", refs) + "]";
    }
}
