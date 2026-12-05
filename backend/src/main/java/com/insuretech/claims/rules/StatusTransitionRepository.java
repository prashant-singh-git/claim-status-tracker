package com.insuretech.claims.rules;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StatusTransitionRepository extends JpaRepository<StatusTransition, Long> {

    Optional<StatusTransition> findByFromStatusAndToStatus(String fromStatus, String toStatus);

    List<StatusTransition> findByFromStatusOrderByIdAsc(String fromStatus);
}
