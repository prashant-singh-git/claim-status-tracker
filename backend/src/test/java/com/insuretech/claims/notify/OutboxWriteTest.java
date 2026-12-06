package com.insuretech.claims.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.insuretech.claims.IntegrationTest;
import com.insuretech.claims.TestClaims;
import com.insuretech.claims.alerts.Alert;
import com.insuretech.claims.alerts.AlertRepository;
import com.insuretech.claims.alerts.AlertState;
import com.insuretech.claims.alerts.AlertType;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class OutboxWriteTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    NotificationRepository notifications;
    @Autowired
    AlertRepository alerts;
    @Autowired
    ObjectMapper json;

    TestClaims api;

    @BeforeEach
    void setUp() {
        api = new TestClaims(mvc);
    }

    List<Notification> forChannel(String claim, Channel channel) {
        return notifications.findByClaimIdOrderByCreatedAtAsc(claim).stream()
                .filter(n -> n.getChannel() == channel)
                .sorted(Comparator.comparingLong(Notification::getSeq))
                .toList();
    }

    @Test
    void createClaim_enqueuesAcknowledgement_perChannel() throws Exception {
        String claim = api.createWithEmailAndSms();

        assertThat(forChannel(claim, Channel.EMAIL)).hasSize(1)
                .allSatisfy(n -> {
                    assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
                    assertThat(n.getTemplateKey()).isEqualTo("claim-lodged");
                    assertThat(n.getRecipient()).isEqualTo("test.person@example.com");
                    assertThat(n.getSeq()).isEqualTo(1);
                });
        assertThat(forChannel(claim, Channel.SMS)).hasSize(1)
                .allSatisfy(n -> assertThat(n.getRecipient()).isEqualTo("+15550000009"));
    }

    @Test
    void statusChange_createsOnePendingNotificationPerChannel_withIncreasingSeq() throws Exception {
        String claim = api.createWithEmailAndSms();

        api.change(claim, "Under Assessment", null, 0).andExpect(status().isOk());

        assertThat(forChannel(claim, Channel.EMAIL)).extracting(Notification::getSeq).containsExactly(1L, 2L);
        assertThat(forChannel(claim, Channel.SMS)).extracting(Notification::getSeq).containsExactly(1L, 2L);
        assertThat(forChannel(claim, Channel.EMAIL).get(1))
                .satisfies(n -> {
                    assertThat(n.getTemplateKey()).isEqualTo("under-assessment");
                    assertThat(n.getStatus()).isEqualTo(NotificationStatus.PENDING);
                    assertThat(n.getNextAttemptAt()).isNotNull();
                    assertThat(n.getAttempts()).isZero();
                });
    }

    @Test
    void claimWithoutContact_createsUndeliverableAndOpenAlert() throws Exception {
        String claim = api.createWithoutContact();
        api.change(claim, "Under Assessment", null, 0).andExpect(status().isOk());

        List<Notification> rows = notifications.findByClaimIdOrderByCreatedAtAsc(claim);
        assertThat(rows).hasSize(2).allSatisfy(n -> {
            assertThat(n.getStatus()).isEqualTo(NotificationStatus.UNDELIVERABLE);
            assertThat(n.getChannel()).isEqualTo(Channel.NONE);
            assertThat(n.getRecipient()).isNull();
        });
        List<Alert> raised = alerts.findByClaimIdOrderByCreatedAtDesc(claim);
        assertThat(raised).hasSize(2).allSatisfy(a -> assertThat(a.getType()).isEqualTo(AlertType.NO_CONTACT));
        // only the newest is still open: the older one described a state the claim has left
        assertThat(raised.stream().filter(a -> a.getState() == AlertState.OPEN)).singleElement()
                .satisfies(a -> assertThat(a.getMessage()).contains("Under Assessment"));

        JsonNode view = api.view(claim);
        assertThat(view.get("alerts")).hasSize(2);
        assertThat(view.get("notifications").get(0).get("status").asText()).isEqualTo("UNDELIVERABLE");
    }

    @Test
    void emailOptInWithMalformedEmail_isTreatedAsNoContact() throws Exception {
        String claim = api.create("not-an-email", null, true, false);

        assertThat(notifications.findByClaimIdOrderByCreatedAtAsc(claim))
                .hasSize(1)
                .allSatisfy(n -> assertThat(n.getStatus()).isEqualTo(NotificationStatus.UNDELIVERABLE));
    }

    @Test
    void rejectedPayload_includesNoteInBody() throws Exception {
        String claim = api.create("only.email@example.com", null, true, false);

        api.change(claim, "Rejected", "Policy lapsed before the incident", 0).andExpect(status().isOk());

        Notification n = forChannel(claim, Channel.EMAIL).get(1);
        assertThat(n.getTemplateKey()).isEqualTo("rejected");
        JsonNode payload = json.readTree(n.getPayloadJson());
        assertThat(payload.get("body").asText()).contains("Policy lapsed before the incident");
        assertThat(payload.get("note").asText()).isEqualTo("Policy lapsed before the incident");
        assertThat(payload.get("status").asText()).isEqualTo("Rejected");
    }

    @Test
    void awaitingDocumentsPayload_includesWhatIsNeeded() throws Exception {
        String claim = api.create("only.email@example.com", null, true, false);
        api.move(claim, "Under Assessment");

        api.change(claim, "Awaiting Documents", "Please send the repair quote", api.version(claim))
                .andExpect(status().isOk());

        Notification n = forChannel(claim, Channel.EMAIL).get(2);
        assertThat(n.getTemplateKey()).isEqualTo("awaiting-documents");
        assertThat(json.readTree(n.getPayloadJson()).get("body").asText()).contains("Please send the repair quote");
    }

    @Test
    void payloadBody_containsTrackingLink_andClaimNumber() throws Exception {
        String claim = api.create("only.email@example.com", null, true, false);
        String trackingCode = api.view(claim).get("trackingCode").asText();

        Notification n = forChannel(claim, Channel.EMAIL).get(0);
        JsonNode payload = json.readTree(n.getPayloadJson());
        assertThat(payload.get("trackingLink").asText()).isEqualTo("http://localhost:5174/" + trackingCode);
        assertThat(payload.get("body").asText()).contains("http://localhost:5174/" + trackingCode).contains(claim);
        assertThat(payload.get("claimNumber").asText()).isEqualTo(claim);
    }

    @Test
    void adjusterView_listsNotifications_withMaskedRecipient() throws Exception {
        String claim = api.create("only.email@example.com", null, true, false);

        JsonNode first = api.view(claim).get("notifications").get(0);
        assertThat(first.get("channel").asText()).isEqualTo("EMAIL");
        assertThat(first.get("status").asText()).isEqualTo("PENDING");
        assertThat(first.get("recipient").asText()).isEqualTo("o***@example.com");
    }

    @Test
    void claimList_countsOpenAlerts() throws Exception {
        String claim = api.createWithoutContact();

        String list = mvc.perform(get("/api/claims").param("q", claim)).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(list).get(0).get("openAlertCount").asLong()).isEqualTo(1);
    }

    @Test
    void newNoContactAlert_supersedesOlderOpenOnesForTheSameClaim() throws Exception {
        String claim = api.createWithoutContact();
        api.move(claim, "Under Assessment");
        api.move(claim, "Approved");

        JsonNode view = api.view(claim);
        java.util.List<JsonNode> open = new java.util.ArrayList<>();
        view.get("alerts").forEach(a -> { if (a.get("state").asText().equals("OPEN")) open.add(a); });
        assertThat(open).hasSize(1);
        assertThat(open.get(0).get("message").asText()).contains("Approved");
        assertThat(view.get("alerts")).as("older alerts are kept as history, resolved").hasSize(3);
    }
}
