package com.nbaencyclopedia.review.cases;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ReviewPolicyRepository extends JpaRepository<ReviewPolicy, CaseType> {

    /**
     * SELECT ... FOR UPDATE on the policy row. Whoever promotes cases of this type holds
     * this lock, so two transactions can't both see "19 in review" and both start one,
     * which would go over the capacity of 20.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ReviewPolicy p where p.caseType = :caseType")
    Optional<ReviewPolicy> lockByCaseType(CaseType caseType);
}
