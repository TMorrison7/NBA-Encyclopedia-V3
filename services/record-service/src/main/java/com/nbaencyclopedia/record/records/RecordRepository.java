package com.nbaencyclopedia.record.records;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface RecordRepository extends JpaRepository<Record, UUID> {

    /** A record with all its versions, loaded in one query (the view needs them after the transaction ends). */
    @EntityGraph(attributePaths = "versions")
    Optional<Record> findWithVersionsById(UUID id);

    /** Loads each record with its versions in one query instead of one query per record. */
    @EntityGraph(attributePaths = "versions")
    @Query("select r from Record r where r.authorId = :authorId and r.lifecycle = com.nbaencyclopedia.record.records.Lifecycle.ACTIVE order by r.createdAt desc")
    List<Record> findActiveByAuthor(UUID authorId);
}
