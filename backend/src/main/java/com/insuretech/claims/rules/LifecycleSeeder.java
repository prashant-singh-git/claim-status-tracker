package com.insuretech.claims.rules;

import java.util.HashSet;
import java.util.Set;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Upserts statuses and transitions from lifecycle.yml on every start; the file wins over the database. */
@Component
@Order(1)
@Transactional
public class LifecycleSeeder implements ApplicationRunner {

    private final LifecycleFile file;
    private final StatusDefRepository statuses;
    private final StatusTransitionRepository transitions;

    public LifecycleSeeder(LifecycleFile file, StatusDefRepository statuses, StatusTransitionRepository transitions) {
        this.file = file;
        this.statuses = statuses;
        this.transitions = transitions;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed();
    }

    public void seed() {
        Set<String> wantedTransitions = new HashSet<>();
        Set<String> wantedStatuses = new HashSet<>();

        for (LifecycleFile.StatusDefn s : file.statuses()) {
            StatusDef def = statuses.findById(s.code()).orElseGet(() -> new StatusDef(s.code()));
            def.setDisplayName(s.displayName());
            def.setCustomerMessage(s.customerMessage());
            def.setNextSteps(s.nextSteps());
            def.setTerminal(s.terminal());
            statuses.save(def);
            wantedStatuses.add(s.code());
        }

        for (LifecycleFile.TransitionDefn t : file.transitions()) {
            StatusTransition row = transitions.findByFromStatusAndToStatus(t.from(), t.to())
                    .orElseGet(() -> new StatusTransition(t.from(), t.to()));
            row.setRequiresNote(t.requiresNote());
            row.setNotifyCustomer(t.notifyCustomer());
            row.setTemplateKey(t.templateKey());
            transitions.save(row);
            wantedTransitions.add(t.from() + "->" + t.to());
        }

        transitions.findAll().stream()
                .filter(row -> !wantedTransitions.contains(row.getFromStatus() + "->" + row.getToStatus()))
                .forEach(transitions::delete);
        statuses.findAll().stream()
                .filter(def -> !wantedStatuses.contains(def.getCode()))
                .forEach(statuses::delete);
    }
}
