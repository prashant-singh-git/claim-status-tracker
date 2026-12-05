package com.insuretech.claims.claims;

import java.time.Clock;
import java.time.Instant;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Appendix B seed claims, inserted only into an empty database. */
@Component
@Order(2)
@Transactional
public class DataSeeder implements ApplicationRunner {

    private final ClaimRepository claims;
    private final CustomerRepository customers;
    private final ClaimStatusHistoryRepository history;
    private final Clock clock;

    public DataSeeder(ClaimRepository claims, CustomerRepository customers, ClaimStatusHistoryRepository history,
                      Clock clock) {
        this.claims = claims;
        this.customers = customers;
        this.history = history;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (claims.count() > 0) {
            return;
        }
        // CLM-1001 Priya: email and SMS opted in. CLM-1002 Marcus: email only. CLM-1003 Elena: no valid contact.
        seed("CLM-1001", "Priya N.", "priya.n@example.com", "+15550000001", true, true, "Lodged",
                "Rear-end collision, bumper damage");
        seed("CLM-1002", "Marcus T.", "marcus.t@example.com", null, true, false, "Under Assessment",
                "Hail damage to roof");
        seed("CLM-1003", "Elena R.", null, null, false, false, "Awaiting Documents",
                "Water damage in kitchen");
    }

    private void seed(String number, String name, String email, String phone, boolean emailOptIn, boolean smsOptIn,
                      String status, String description) {
        Customer customer = new Customer();
        customer.setName(name);
        customer.setEmail(email);
        customer.setPhone(phone);
        customer.setEmailOptIn(emailOptIn);
        customer.setSmsOptIn(smsOptIn);
        customers.save(customer);

        Instant now = clock.instant();
        Claim claim = new Claim();
        claim.setId(number);
        claim.setCustomer(customer);
        claim.setDescription(description);
        claim.setStatus(status);
        claim.setTrackingCode(TrackingCodes.generate());
        claim.setCreatedAt(now);
        claim.setUpdatedAt(now);
        claims.save(claim);

        ClaimStatusHistory row = new ClaimStatusHistory();
        row.setClaimId(number);
        row.setToStatus(status);
        row.setActor("system");
        row.setAt(now);
        history.save(row);
    }
}
