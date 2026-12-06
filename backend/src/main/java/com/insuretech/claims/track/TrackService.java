package com.insuretech.claims.track;

import com.insuretech.claims.claims.Claim;
import com.insuretech.claims.claims.ClaimRepository;
import com.insuretech.claims.claims.ClaimStatusHistory;
import com.insuretech.claims.claims.ClaimStatusHistoryRepository;
import com.insuretech.claims.rules.LifecycleRules;
import com.insuretech.claims.rules.StatusDef;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TrackService {

    private final ClaimRepository claims;
    private final ClaimStatusHistoryRepository history;
    private final LifecycleRules rules;

    public TrackService(ClaimRepository claims, ClaimStatusHistoryRepository history, LifecycleRules rules) {
        this.claims = claims;
        this.history = history;
        this.rules = rules;
    }

    @Transactional(readOnly = true)
    public TrackView view(String trackingCode) {
        Claim claim = claims.findByTrackingCode(trackingCode).orElseThrow(TrackNotFoundException::new);
        List<ClaimStatusHistory> newestFirst = history.findByClaimIdOrderByIdDesc(claim.getId());
        List<ClaimStatusHistory> oldestFirst = new ArrayList<>(newestFirst);
        Collections.reverse(oldestFirst);
        List<TrackView.Step> timeline = oldestFirst.stream()
                .map(h -> new TrackView.Step(h.getToStatus(), rules.status(h.getToStatus()).getDisplayName(),
                        h.getAt()))
                .toList();
        StatusDef def = rules.status(claim.getStatus());
        String note = newestFirst.isEmpty() ? null : newestFirst.get(0).getNote();
        return new TrackView(claim.getId(), firstName(claim.getCustomer().getName()), claim.getStatus(),
                def.getDisplayName(), def.getCustomerMessage(), def.getNextSteps(), note, def.isTerminal(), timeline,
                claim.getUpdatedAt());
    }

    @Transactional(readOnly = true)
    public void requireExists(String trackingCode) {
        if (claims.findByTrackingCode(trackingCode).isEmpty()) {
            throw new TrackNotFoundException();
        }
    }

    private static String firstName(String name) {
        String trimmed = name == null ? "" : name.trim();
        int space = trimmed.indexOf(' ');
        return space > 0 ? trimmed.substring(0, space) : trimmed;
    }

    public static class TrackNotFoundException extends RuntimeException {
        public TrackNotFoundException() {
            super("No claim matches that tracking code");
        }
    }
}
