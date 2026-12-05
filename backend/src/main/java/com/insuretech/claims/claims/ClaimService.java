package com.insuretech.claims.claims;

import com.insuretech.claims.rules.LifecycleRules;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClaimService {

    private final ClaimRepository claims;
    private final CustomerRepository customers;
    private final ClaimStatusHistoryRepository history;
    private final LifecycleRules rules;
    private final ClaimNumberGenerator numbers;
    private final Clock clock;

    public ClaimService(ClaimRepository claims, CustomerRepository customers, ClaimStatusHistoryRepository history,
                        LifecycleRules rules, ClaimNumberGenerator numbers, Clock clock) {
        this.claims = claims;
        this.customers = customers;
        this.history = history;
        this.rules = rules;
        this.numbers = numbers;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ClaimSummary> list(String q) {
        String term = q == null ? "" : q.trim();
        return claims.search(term).stream()
                .map(c -> new ClaimSummary(c.getId(), c.getCustomer().getName(), c.getStatus(), 0L))
                .toList();
    }

    @Transactional(readOnly = true)
    public ClaimView get(String claimNumber) {
        return toView(claims.findById(claimNumber).orElseThrow(() -> new ClaimNotFoundException(claimNumber)));
    }

    @Transactional
    public ClaimView create(CreateClaimRequest req, String actor, String correlationId) {
        Customer customer = new Customer();
        customer.setName(req.customerName().trim());
        customer.setEmail(req.email());
        customer.setPhone(req.phone());
        customer.setEmailOptIn(req.emailOptIn());
        customer.setSmsOptIn(req.smsOptIn());
        customers.save(customer);

        Instant now = clock.instant();
        Claim claim = new Claim();
        claim.setId(numbers.next());
        claim.setCustomer(customer);
        claim.setDescription(req.description());
        claim.setStatus(rules.initialStatus());
        claim.setTrackingCode(TrackingCodes.generate());
        claim.setCreatedAt(now);
        claim.setUpdatedAt(now);
        claims.save(claim);

        ClaimStatusHistory row = new ClaimStatusHistory();
        row.setClaimId(claim.getId());
        row.setFromStatus(null);
        row.setToStatus(claim.getStatus());
        row.setActor(actor);
        row.setAt(now);
        row.setCorrelationId(correlationId);
        history.save(row);

        return toView(claim);
    }

    /** Builds the adjuster view; callers must be inside a transaction. */
    ClaimView toView(Claim c) {
        List<ClaimView.AllowedNext> allowed = rules.allowedFrom(c.getStatus()).stream()
                .map(t -> new ClaimView.AllowedNext(t.to(), t.requiresNote()))
                .toList();
        List<ClaimView.HistoryEntry> entries = history.findByClaimIdOrderByIdDesc(c.getId()).stream()
                .map(h -> new ClaimView.HistoryEntry(h.getFromStatus(), h.getToStatus(), h.getNote(), h.getActor(),
                        h.getAt()))
                .toList();
        return new ClaimView(c.getId(), c.getCustomer().getName(), c.getDescription(), c.getStatus(),
                rules.status(c.getStatus()).getDisplayName(), c.getVersion(), c.getTrackingCode(), allowed, entries,
                List.of(), List.of());
    }
}
