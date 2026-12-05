package com.insuretech.claims.alerts;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertRepository extends JpaRepository<Alert, String> {

    List<Alert> findByClaimIdOrderByCreatedAtDesc(String claimId);

    long countByClaimIdAndState(String claimId, AlertState state);
}
