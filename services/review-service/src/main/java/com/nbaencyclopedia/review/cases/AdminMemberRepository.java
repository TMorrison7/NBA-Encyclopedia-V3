package com.nbaencyclopedia.review.cases;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AdminMemberRepository extends JpaRepository<AdminMember, UUID> {
}
