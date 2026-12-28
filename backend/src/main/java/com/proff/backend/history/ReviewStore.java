package com.proff.backend.history;

import java.util.*;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.transaction.annotation.Transactional;

public interface ReviewStore extends JpaRepository<ReviewEntry, UUID> {
    List<ReviewEntry> findByOwnerIdOrderByCreatedAtDesc(String ownerId, Pageable page);
    Optional<ReviewEntry> findFirstByStateOrderByCreatedAtAsc(String state);
    long countByOwnerId(String owner);
    long countByOwnerIdAndResultIsNotNull(String owner);
    long countByOwnerIdAndRepositoryIsNotNull(String owner);

    @Query("""
        select e from ReviewEntry e where e.ownerId = :owner
          and (:source = 'all' or (:source = 'manual' and e.repository is null)
               or (:source = 'github' and e.repository is not null))
          and (:query = '' or locate(:query, lower(e.language)) > 0
               or locate(:query, lower(e.repository)) > 0
               or locate(:query, lower(e.state)) > 0 or locate(:query, lower(e.result)) > 0)
        order by e.createdAt desc, e.id desc
        """)
    org.springframework.data.domain.Page<ReviewEntry> search(String owner, String source, String query, Pageable page);

    boolean existsByJobKey(String key);

    @Transactional
    @Modifying
    @Query("update ReviewEntry e set e.state='RUNNING', e.startedAt=?2 where e.id=?1 and e.state='QUEUED'")
    int claim(UUID id, java.time.Instant startedAt);

    @Transactional
    @Modifying
    @Query("update ReviewEntry e set e.state='INTERRUPTED', e.errorCode='INTERRUPTED' where e.state='RUNNING' and coalesce(e.startedAt, e.createdAt) < ?1")
    int markInterrupted(java.time.Instant cutoff);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from ReviewEntry e where e.ownerId=?1 and e.id=?2 and e.jobKey is null")
    int removeManual(String owner, UUID id);
}
