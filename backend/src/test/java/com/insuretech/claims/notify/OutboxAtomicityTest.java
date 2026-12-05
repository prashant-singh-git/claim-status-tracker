package com.insuretech.claims.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.insuretech.claims.IntegrationTest;
import com.insuretech.claims.TestClaims;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class OutboxAtomicityTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    NotificationRepository notifications;
    @SpyBean
    NotificationWriter writer;

    @AfterEach
    void resetSpy() {
        Mockito.reset(writer);
    }

    @Test
    void failureWritingNotification_rollsBackStatusAndAudit() throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.createWithEmailAndSms();
        long notificationsBefore = notifications.findByClaimIdOrderByCreatedAtAsc(claim).size();
        doThrow(new IllegalStateException("outbox write failed")).when(writer).enqueue(any(), any(), any());

        assertThatThrownBy(() -> api.change(claim, "Under Assessment", null, 0))
                .hasRootCauseMessage("outbox write failed");

        JsonNode view = api.view(claim);
        assertThat(view.get("status").asText()).isEqualTo("Lodged");
        assertThat(view.get("version").asLong()).isZero();
        assertThat(view.get("history")).hasSize(1);
        assertThat(notifications.findByClaimIdOrderByCreatedAtAsc(claim)).hasSize((int) notificationsBefore);
    }
}
