package com.insuretech.claims.alerts;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertRepository extends JpaRepository<Alert, String> {

    List<Alert> findByClaimIdOrderByCreatedAtDesc(String claimId);

    List<Alert> findByStateOrderByCreatedAtDesc(AlertState state);

    List<Alert> findByNotificationId(String notificationId);

    List<Alert> findByClaimIdAndTypeAndState(String claimId, AlertType type, AlertState state);

    long countByClaimIdAndState(String claimId, AlertState state);
}
