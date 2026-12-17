package com.nbaencyclopedia.review.cases;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ReviewVoteRepository extends JpaRepository<ReviewVote, UUID> {

    Optional<ReviewVote> findByCaseIdAndAdminId(UUID caseId, UUID adminId);

    List<ReviewVote> findByCaseIdOrderByCastAtAsc(UUID caseId);
}
