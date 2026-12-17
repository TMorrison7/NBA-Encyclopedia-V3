package com.nbaencyclopedia.review.cases;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReviewCaseRepository extends JpaRepository<ReviewCase, UUID> {

    long countByCaseTypeAndState(CaseType caseType, CaseState state);

    /** The queue for one type, oldest first. */
    List<ReviewCase> findByCaseTypeAndStateOrderByQueuedAtAsc(CaseType caseType, CaseState state, Limit limit);

    /** The admin page lists. */
    List<ReviewCase> findByStateOrderByQueuedAtAsc(CaseState state);

    List<ReviewCase> findByCaseTypeAndStateOrderByQueuedAtAsc(CaseType caseType, CaseState state);
}
