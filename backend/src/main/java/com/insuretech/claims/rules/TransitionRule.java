package com.insuretech.claims.rules;

/** One allowed move in the claim lifecycle, as configured in lifecycle.yml. */
public record TransitionRule(String from, String to, boolean requiresNote, boolean notifyCustomer,
                             String templateKey) {
}
