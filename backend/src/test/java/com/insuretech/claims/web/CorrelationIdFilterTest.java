package com.insuretech.claims.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.insuretech.claims.IntegrationTest;
import com.insuretech.claims.TestClaims;
import com.insuretech.claims.claims.ClaimStatusHistory;
import com.insuretech.claims.claims.ClaimStatusHistoryRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class CorrelationIdFilterTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ClaimStatusHistoryRepository history;

    @Test
    void generatesIdWhenMissing_andEchoesIt() throws Exception {
        String id = mvc.perform(get("/api/claims")).andExpect(status().isOk()).andReturn().getResponse()
                .getHeader("X-Correlation-Id");

        assertThat(id).isNotBlank();
        assertThat(UUID.fromString(id)).isNotNull();
    }

    @Test
    void reusesIncomingId() throws Exception {
        String id = mvc.perform(get("/api/claims").header("X-Correlation-Id", "trace-42")).andReturn().getResponse()
                .getHeader("X-Correlation-Id");

        assertThat(id).isEqualTo("trace-42");
    }

    @Test
    void replacesAnUnsafeIncomingId() throws Exception {
        // a newline or an enormous value would let a caller forge log lines or bloat every row
        String id = mvc.perform(get("/api/claims").header("X-Correlation-Id", "x".repeat(200))).andReturn()
                .getResponse().getHeader("X-Correlation-Id");

        assertThat(id).hasSizeLessThanOrEqualTo(64).isNotEqualTo("x".repeat(200));
        String id2 = mvc.perform(get("/api/claims").header("X-Correlation-Id", "bad id with spaces")).andReturn()
                .getResponse().getHeader("X-Correlation-Id");
        assertThat(id2).isNotEqualTo("bad id with spaces");
    }

    @Test
    void errorResponsesCarryTheIdToo() throws Exception {
        String id = mvc.perform(get("/api/claims/NOPE")).andExpect(status().isNotFound()).andReturn().getResponse()
                .getHeader("X-Correlation-Id");

        assertThat(id).isNotBlank();
    }

    @Test
    void statusChange_storesTheCallersCorrelationIdInHistory() throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.createWithEmailAndSms();

        mvc.perform(post("/api/claims/" + claim + "/status").header("X-Adjuster-Id", "adj-1")
                        .header("X-Correlation-Id", "corr-777").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toStatus\":\"Under Assessment\",\"version\":0}"))
                .andExpect(status().isOk());

        ClaimStatusHistory newest = history.findByClaimIdOrderByIdDesc(claim).get(0);
        assertThat(newest.getCorrelationId()).isEqualTo("corr-777");
    }

    @Test
    void statusChange_withoutHeader_storesTheGeneratedId() throws Exception {
        TestClaims api = new TestClaims(mvc);
        String claim = api.createWithEmailAndSms();

        String echoed = mvc.perform(post("/api/claims/" + claim + "/status").header("X-Adjuster-Id", "adj-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"toStatus\":\"Under Assessment\",\"version\":0}"))
                .andExpect(status().isOk()).andReturn().getResponse().getHeader("X-Correlation-Id");

        assertThat(history.findByClaimIdOrderByIdDesc(claim).get(0).getCorrelationId()).isEqualTo(echoed);
    }
}
