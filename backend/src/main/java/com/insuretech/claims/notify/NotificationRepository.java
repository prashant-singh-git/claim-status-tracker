package com.insuretech.claims.notify;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, String> {

    List<Notification> findByClaimIdOrderByCreatedAtAsc(String claimId);

    @Query("select coalesce(max(n.seq), 0) from Notification n where n.claimId = :claimId and n.channel = :channel")
    long maxSeq(@Param("claimId") String claimId, @Param("channel") Channel channel);
}
