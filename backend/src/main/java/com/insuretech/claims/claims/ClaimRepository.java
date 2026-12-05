package com.insuretech.claims.claims;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClaimRepository extends JpaRepository<Claim, String> {

    @Query("""
            select c from Claim c
            where lower(c.id) like lower(concat('%', :q, '%'))
               or lower(c.customer.name) like lower(concat('%', :q, '%'))
            order by c.id""")
    List<Claim> search(@Param("q") String q);

    @Query("select distinct c.status from Claim c")
    List<String> distinctStatuses();

    Optional<Claim> findByTrackingCode(String trackingCode);
}
