package com.insuretech.claims.claims;

import com.insuretech.claims.alerts.AlertRepository;
import com.insuretech.claims.alerts.AlertState;
import com.insuretech.claims.notify.Notification;
import com.insuretech.claims.notify.NotificationRepository;
import com.insuretech.claims.notify.NotificationWriter;
import com.insuretech.claims.rules.LifecycleRules;
import com.insuretech.claims.rules.TransitionRule;
import com.insuretech.claims.track.ClaimChangedEvent;
import com.insuretech.claims.web.PiiMasker;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ClaimService {

    private final ClaimRepository claims;
    private final CustomerRepository customers;
    private final ClaimStatusHistoryRepository history;
    private final LifecycleRules rules;
    private final ClaimNumberGenerator numbers;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final NotificationWriter notificationWriter;
    private final NotificationRepository notifications;
    private final AlertRepository alerts;
    private final ApplicationEventPublisher events;

    public ClaimService(ClaimRepository claims, CustomerRepository customers, ClaimStatusHistoryRepository history,
                        LifecycleRules rules, ClaimNumberGenerator numbers, Clock clock,
                        PlatformTransactionManager txManager, NotificationWriter notificationWriter,
                        NotificationRepository notifications, AlertRepository alerts,
                        ApplicationEventPublisher events) {
        this.claims = claims;
        this.customers = customers;
        this.history = history;
        this.rules = rules;
        this.numbers = numbers;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
        this.notificationWriter = notificationWriter;
        this.notifications = notifications;
        this.alerts = alerts;
        this.events = events;
    }

    /**
     * Moves a claim to a new status. The claim update, the audit row (and later the notification intent) commit in
     * one transaction. A stale client version, or a concurrent writer that wins the race, is a conflict.
     */
    public ClaimView changeStatus(String claimNumber, ChangeStatusRequest req, String actor, String correlationId) {
        try {
            return tx.execute(status -> doChangeStatus(claimNumber, req, actor, correlationId));
        } catch (OptimisticLockingFailureException e) {
            // Lost a race at flush/commit time; report the winner's state (read in a fresh transaction).
            throw new StatusChangeExceptions.VersionConflictException(get(claimNumber));
        }
    }

    private ClaimView doChangeStatus(String claimNumber, ChangeStatusRequest req, String actor, String correlationId) {
        Claim claim = claims.findById(claimNumber).orElseThrow(() -> new ClaimNotFoundException(claimNumber));
        if (req.version() != claim.getVersion()) {
            throw new StatusChangeExceptions.VersionConflictException(toView(claim));
        }
        String to = req.toStatus();
        if (!rules.isKnownStatus(to)) {
            throw new StatusChangeExceptions.UnknownStatusException(to);
        }
        String from = claim.getStatus();
        TransitionRule rule = rules.find(from, to)
                .orElseThrow(() -> new StatusChangeExceptions.InvalidTransitionException(from, to));
        String note = req.note() == null ? null : req.note().trim();
        if (rule.requiresNote() && (note == null || note.isEmpty())) {
            throw new StatusChangeExceptions.NoteRequiredException(to);
        }

        Instant now = clock.instant();
        claim.setStatus(to);
        claim.setUpdatedAt(now);

        ClaimStatusHistory row = new ClaimStatusHistory();
        row.setClaimId(claim.getId());
        row.setFromStatus(from);
        row.setToStatus(to);
        row.setNote(note == null || note.isEmpty() ? null : note);
        row.setActor(actor);
        row.setAt(now);
        row.setCorrelationId(correlationId);
        ClaimStatusHistory saved = history.save(row);
        if (rule.notifyCustomer()) {
            notificationWriter.enqueue(claim, saved, rule.templateKey()); // same transaction: all or nothing
        }

        claims.saveAndFlush(claim); // surfaces an optimistic-lock failure here, inside the transaction
        events.publishEvent(new ClaimChangedEvent(claim.getTrackingCode())); // delivered only after commit
        return toView(claim);
    }

    @Transactional(readOnly = true)
    public List<ClaimSummary> list(String q) {
        String term = q == null ? "" : q.trim();
        return claims.search(term).stream()
                .map(c -> new ClaimSummary(c.getId(), c.getCustomer().getName(), c.getStatus(),
                        alerts.countByClaimIdAndState(c.getId(), AlertState.OPEN)))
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
        ClaimStatusHistory saved = history.save(row);
        notificationWriter.enqueue(claim, saved, rules.initialTemplateKey()); // acknowledgement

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
        List<ClaimView.NotificationView> notificationViews = notifications.findByClaimIdOrderByCreatedAtAsc(c.getId())
                .stream()
                .sorted(Comparator.comparing(Notification::getCreatedAt).thenComparing(Notification::getSeq)
                        .reversed())
                .map(ClaimView.NotificationView::from)
                .toList();
        List<ClaimView.AlertView> alertViews = alerts.findByClaimIdOrderByCreatedAtDesc(c.getId()).stream()
                .map(ClaimView.AlertView::from)
                .toList();
        return new ClaimView(c.getId(), c.getCustomer().getName(), c.getDescription(), c.getStatus(),
                rules.status(c.getStatus()).getDisplayName(), c.getVersion(), c.getTrackingCode(), allowed, entries,
                notificationViews, alertViews);
    }
}
