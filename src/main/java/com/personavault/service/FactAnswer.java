/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.service;

import java.util.Objects;

/**
 * A ready-made answer rendered from a stored fact (ADR-023 fact tier).
 *
 * <p>No model is involved: the sentence, its confidence and its citation are assembled from
 * the fact row, so an exact-value question is answered in one indexed read and cannot
 * hallucinate.
 *
 * @param text the full answer, including confidence and footnote
 * @param slug the wiki page the fact belongs to, used for the citation frame
 * @param title the page title, used for the citation frame
 * @param factKey the fact that answered, e.g. {@code expiryDate}
 * @param factId the fact row, for the {@code [^f:...]} marker
 */
public record FactAnswer(String text, String slug, String title, String factKey, Long factId) {

    /**
     * Rejects nulls so a citation can always be built.
     */
    public FactAnswer {
        Objects.requireNonNull(text, "text is required");
        Objects.requireNonNull(slug, "slug is required");
        Objects.requireNonNull(title, "title is required");
        Objects.requireNonNull(factKey, "factKey is required");
    }
}
