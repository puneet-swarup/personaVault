/*
 * Copyright 2026 Puneet Swarup.
 * Licensed under the PersonaVault project terms.
 */
package com.personavault.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.personavault.entity.ClaimConflict;

// Data access for the contradiction review queue (ADR-020).
public interface ClaimConflictRepository extends JpaRepository<ClaimConflict, Long> {

    // The review queue, oldest first.
    List<ClaimConflict> findByStatusOrderByCreatedAtAsc(String status);

    // Used by the wiki compiler to decide whether a page needs a review flag.
    boolean existsByEntityIdAndStatus(Long entityId, String status);

    // Deletion cascade (ADR-026): every open conflict touching a fact that is going stale.
    @Query("select c from ClaimConflict c where c.status = :status "
            + "and (c.factAId in :factIds or c.factBId in :factIds)")
    List<ClaimConflict> findOpenConflictsTouching(@Param("factIds") List<Long> factIds, @Param("status") String status);

    // Keeps detection idempotent: the same pair is never recorded twice.
    boolean existsByFactAIdAndFactBIdAndStatus(Long factAId, Long factBId, String status);
}
