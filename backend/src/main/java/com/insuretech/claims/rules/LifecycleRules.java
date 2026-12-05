package com.insuretech.claims.rules;

import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Read access to the configured lifecycle. The engine asks; it never hardcodes a status. */
@Service
public class LifecycleRules {

    private final StatusDefRepository statuses;
    private final StatusTransitionRepository transitions;
    private final LifecycleFile file;

    public LifecycleRules(StatusDefRepository statuses, StatusTransitionRepository transitions, LifecycleFile file) {
        this.statuses = statuses;
        this.transitions = transitions;
        this.file = file;
    }

    public Optional<TransitionRule> find(String from, String to) {
        return transitions.findByFromStatusAndToStatus(from, to).map(LifecycleRules::toRule);
    }

    public List<TransitionRule> allowedFrom(String status) {
        return transitions.findByFromStatusOrderByIdAsc(status).stream().map(LifecycleRules::toRule).toList();
    }

    public boolean isKnownStatus(String status) {
        return status != null && statuses.existsById(status);
    }

    public StatusDef status(String code) {
        return statuses.findById(code).orElseThrow(() -> new IllegalArgumentException("Unknown status: " + code));
    }

    public String initialStatus() {
        return file.initial().status();
    }

    public String initialTemplateKey() {
        return file.initial().templateKey();
    }

    private static TransitionRule toRule(StatusTransition t) {
        return new TransitionRule(t.getFromStatus(), t.getToStatus(), t.isRequiresNote(), t.isNotifyCustomer(),
                t.getTemplateKey());
    }
}
