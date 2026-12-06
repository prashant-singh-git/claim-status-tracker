package com.insuretech.claims.notify;

import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface NotificationRepository extends JpaRepository<Notification, String> {

    List<Notification> findByClaimIdOrderByCreatedAtAsc(String claimId);

    @Query("select coalesce(max(n.seq), 0) from Notification n where n.claimId = :claimId and n.channel = :channel")
    long maxSeq(@Param("claimId") String claimId, @Param("channel") Channel channel);

    /**
     * Due notifications in send order. A notification is held back while an EARLIER one (lower seq) for the same
     * claim and channel is still PENDING or IN_FLIGHT, so a customer never sees "Approved" before "Under Assessment".
     * A FAILED or UNDELIVERABLE earlier notification does not block later ones.
     */
    @Query("""
            select n from Notification n
            where n.status = com.insuretech.claims.notify.NotificationStatus.PENDING
              and n.nextAttemptAt <= :now
              and not exists (
                  select e.id from Notification e
                  where e.claimId = n.claimId and e.channel = n.channel and e.seq < n.seq
                    and e.status in (com.insuretech.claims.notify.NotificationStatus.PENDING,
                                     com.insuretech.claims.notify.NotificationStatus.IN_FLIGHT))
            order by n.createdAt asc, n.seq asc""")
    List<Notification> findDue(@Param("now") Instant now, Pageable page);

    /** Takes a lease on a PENDING row; returns 0 if somebody else got there first. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Notification n
               set n.status = com.insuretech.claims.notify.NotificationStatus.IN_FLIGHT,
                   n.lockedUntil = :until, n.updatedAt = :now
             where n.id = :id and n.status = com.insuretech.claims.notify.NotificationStatus.PENDING""")
    int claim(@Param("id") String id, @Param("until") Instant until, @Param("now") Instant now);

    /** Returns rows whose dispatcher died (lease expired) to PENDING so they are picked up again. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Notification n
               set n.status = com.insuretech.claims.notify.NotificationStatus.PENDING,
                   n.lockedUntil = null, n.updatedAt = :now
             where n.status = com.insuretech.claims.notify.NotificationStatus.IN_FLIGHT and n.lockedUntil < :now""")
    int reclaimExpiredLeases(@Param("now") Instant now);

    /** Manual retry: only a FAILED row may be put back; returns 0 otherwise. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Notification n
               set n.status = com.insuretech.claims.notify.NotificationStatus.PENDING,
                   n.attempts = 0, n.nextAttemptAt = :now, n.lockedUntil = null, n.lastError = null, n.budgetStartedAt = :now,
                   n.updatedAt = :now
             where n.id = :id and n.status = com.insuretech.claims.notify.NotificationStatus.FAILED""")
    int requeueFailed(@Param("id") String id, @Param("now") Instant now);
}
