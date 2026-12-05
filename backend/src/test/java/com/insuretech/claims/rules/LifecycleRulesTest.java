package com.insuretech.claims.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.insuretech.claims.IntegrationTest;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@IntegrationTest
class LifecycleRulesTest {

    @Autowired
    LifecycleRules rules;

    static final List<String> ALL = List.of(
            "Lodged", "Under Assessment", "Awaiting Documents", "Approved",
            "Repair in Progress", "Settled", "Rejected");

    @Test
    void allowedFrom_lodged_returnsUnderAssessmentAndRejected() {
        assertThat(rules.allowedFrom("Lodged"))
                .extracting(TransitionRule::to)
                .containsExactlyInAnyOrder("Under Assessment", "Rejected");
    }

    @Test
    void awaitingDocuments_onlyExitIsUnderAssessment() {
        assertThat(rules.allowedFrom("Awaiting Documents"))
                .extracting(TransitionRule::to)
                .containsExactly("Under Assessment");
    }

    @Test
    void terminalStatuses_haveNoExits() {
        assertThat(rules.allowedFrom("Rejected")).isEmpty();
        assertThat(rules.allowedFrom("Settled")).isEmpty();
        assertThat(rules.status("Rejected").isTerminal()).isTrue();
        assertThat(rules.status("Settled").isTerminal()).isTrue();
    }

    @Test
    void noteRequired_forRejectedAndAwaitingDocumentsOnly() {
        Set<String> targetsRequiringNote = ALL.stream()
                .flatMap(from -> rules.allowedFrom(from).stream())
                .filter(TransitionRule::requiresNote)
                .map(TransitionRule::to)
                .collect(Collectors.toSet());
        assertThat(targetsRequiringNote).containsExactlyInAnyOrder("Rejected", "Awaiting Documents");
    }

    @Test
    void everyTransition_notifies() {
        assertThat(ALL.stream().flatMap(from -> rules.allowedFrom(from).stream()))
                .isNotEmpty()
                .allMatch(TransitionRule::notifyCustomer)
                .allMatch(t -> t.templateKey() != null && !t.templateKey().isBlank());
    }

    @Test
    void find_returnsTheRule_orEmpty() {
        assertThat(rules.find("Lodged", "Under Assessment")).isPresent();
        assertThat(rules.find("Lodged", "Approved")).isEmpty();
    }

    @Test
    void knowsAllSevenStatuses_andTheInitialOne() {
        assertThat(ALL).allMatch(rules::isKnownStatus);
        assertThat(rules.isKnownStatus("Nope")).isFalse();
        assertThat(rules.initialStatus()).isEqualTo("Lodged");
        assertThat(rules.initialTemplateKey()).isEqualTo("claim-lodged");
    }
}
