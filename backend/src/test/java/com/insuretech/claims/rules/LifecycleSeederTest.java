package com.insuretech.claims.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.insuretech.claims.IntegrationTest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class LifecycleSeederTest {

    @Autowired
    LifecycleSeeder seeder;
    @Autowired
    StatusDefRepository statuses;
    @Autowired
    StatusTransitionRepository transitions;
    @Autowired
    StartupValidator validator;

    @Test
    void seeding_isIdempotent() {
        long statusCount = statuses.count();
        long transitionCount = transitions.count();

        seeder.seed();
        seeder.seed();

        assertThat(statuses.count()).isEqualTo(statusCount).isEqualTo(7);
        assertThat(transitions.count()).isEqualTo(transitionCount).isEqualTo(9);
    }

    @Test
    void fileWinsOverEditedRow() {
        StatusTransition row = transitions.findByFromStatusAndToStatus("Lodged", "Under Assessment").orElseThrow();
        row.setNotifyCustomer(false);
        transitions.save(row);

        seeder.seed();

        assertThat(transitions.findByFromStatusAndToStatus("Lodged", "Under Assessment").orElseThrow().isNotifyCustomer())
                .isTrue();
    }

    @Test
    void startupValidator_failsWhenClaimHasUnknownStatus() {
        assertThatThrownBy(() -> validator.validate(List.of("Lodged", "Mystery")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Mystery");
    }

    @Test
    void startupValidator_acceptsKnownStatuses() {
        validator.validate(List.of("Lodged", "Settled"));
    }
}
