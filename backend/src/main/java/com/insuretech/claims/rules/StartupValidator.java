package com.insuretech.claims.rules;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Refuses to start when stored claims reference a status the configured lifecycle does not define. */
@Component
public class StartupValidator {

    private final LifecycleRules rules;

    public StartupValidator(LifecycleRules rules) {
        this.rules = rules;
    }

    public void validate(Collection<String> claimStatuses) {
        Set<String> unknown = new LinkedHashSet<>();
        for (String status : claimStatuses) {
            if (!rules.isKnownStatus(status)) {
                unknown.add(status);
            }
        }
        if (!unknown.isEmpty()) {
            throw new IllegalStateException("Claims reference statuses missing from the lifecycle rules: " + unknown);
        }
    }
}
