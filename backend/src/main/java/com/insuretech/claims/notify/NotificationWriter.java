package com.insuretech.claims.notify;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.insuretech.claims.alerts.Alert;
import com.insuretech.claims.alerts.AlertRepository;
import com.insuretech.claims.alerts.AlertState;
import com.insuretech.claims.alerts.AlertType;
import com.insuretech.claims.claims.Claim;
import com.insuretech.claims.claims.ClaimStatusHistory;
import com.insuretech.claims.config.AppProperties;
import com.insuretech.claims.rules.LifecycleRules;
import com.insuretech.claims.rules.StatusDef;
import com.insuretech.claims.web.PiiMasker;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Writes the outbox rows for a status change. Must be called inside the status-change transaction so the claim
 * update, the audit row and these rows commit or roll back together.
 */
@Component
public class NotificationWriter {

    private static final Logger log = LoggerFactory.getLogger(NotificationWriter.class);

    private final ContactResolver contacts;
    private final MessageTemplates templates;
    private final NotificationRepository notifications;
    private final AlertRepository alerts;
    private final LifecycleRules rules;
    private final AppProperties props;
    private final Clock clock;
    private final ObjectMapper json;

    public NotificationWriter(ContactResolver contacts, MessageTemplates templates, NotificationRepository notifications,
                              AlertRepository alerts, LifecycleRules rules, AppProperties props, Clock clock,
                              ObjectMapper json) {
        this.contacts = contacts;
        this.templates = templates;
        this.notifications = notifications;
        this.alerts = alerts;
        this.rules = rules;
        this.props = props;
        this.clock = clock;
        this.json = json;
    }

    public void enqueue(Claim claim, ClaimStatusHistory history, String templateKey) {
        Instant now = clock.instant();
        String toStatus = history.getToStatus();
        StatusDef def = rules.status(toStatus);
        String trackingLink = props.trackerBaseUrl() + "/" + claim.getTrackingCode();
        String note = history.getNote();

        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("firstName", firstName(claim.getCustomer().getName()));
        vars.put("claimNumber", claim.getId());
        vars.put("statusMessage", def.getCustomerMessage());
        vars.put("nextSteps", def.getNextSteps());
        vars.put("trackingLink", trackingLink);
        vars.put("note", note);

        List<ContactResolver.ChannelTarget> targets = contacts.channelsFor(claim.getCustomer());
        if (targets.isEmpty()) {
            Notification n = new Notification(claim.getId(), history.getId(), nextSeq(claim, Channel.NONE),
                    Channel.NONE, null, templateKey, payload(claim, toStatus, note, trackingLink, null),
                    NotificationStatus.UNDELIVERABLE, now);
            n.setLastError("No valid contact details");
            notifications.save(n);
            // the newest alert describes where the claim is now; earlier ones are about states it has left
            alerts.findByClaimIdAndTypeAndState(claim.getId(), AlertType.NO_CONTACT, AlertState.OPEN)
                    .forEach(old -> old.setState(AlertState.RESOLVED));
            alerts.save(new Alert(claim.getId(), n.getId(), AlertType.NO_CONTACT,
                    "No valid contact details for " + claim.getId() + "; the customer was not told the claim is now '"
                            + toStatus + "'.", now));
            return;
        }
        for (ContactResolver.ChannelTarget target : targets) {
            String body = templates.render(templateKey, target.channel(), vars);
            Notification queued = notifications.save(new Notification(claim.getId(), history.getId(),
                    nextSeq(claim, target.channel()),
                    target.channel(), target.recipient(), templateKey,
                    payload(claim, toStatus, note, trackingLink, body), NotificationStatus.PENDING, now));
            log.info("Queued notification {} ({} to {}) for {}", queued.getId(), target.channel(),
                    PiiMasker.mask(target.recipient()), claim.getId());
        }
    }

    private long nextSeq(Claim claim, Channel channel) {
        return notifications.maxSeq(claim.getId(), channel) + 1;
    }

    private String payload(Claim claim, String status, String note, String trackingLink, String body) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("claimNumber", claim.getId());
        p.put("status", status);
        p.put("note", note);
        p.put("trackingLink", trackingLink);
        if (body != null) {
            p.put("body", body);
        }
        try {
            return json.writeValueAsString(p);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialise notification payload", e);
        }
    }

    private static String firstName(String name) {
        String trimmed = name == null ? "" : name.trim();
        int space = trimmed.indexOf(' ');
        return space > 0 ? trimmed.substring(0, space) : trimmed;
    }
}
