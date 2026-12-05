package com.insuretech.claims;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** HTTP-level helpers so each test can work on its own fresh claim. */
public class TestClaims {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final MockMvc mvc;

    public TestClaims(MockMvc mvc) {
        this.mvc = mvc;
    }

    /** Creates a claim; returns its claim number. */
    public String create(String email, String phone, boolean emailOptIn, boolean smsOptIn) throws Exception {
        String body = JSON.writeValueAsString(java.util.Map.of(
                "customerName", "Test Person",
                "email", email == null ? "" : email,
                "phone", phone == null ? "" : phone,
                "emailOptIn", emailOptIn,
                "smsOptIn", smsOptIn,
                "description", "test claim"));
        String json = mvc.perform(post("/api/claims").header("X-Adjuster-Id", "setup")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse().getContentAsString();
        return JSON.readTree(json).get("claimNumber").asText();
    }

    public String createWithEmailAndSms() throws Exception {
        return create("test.person@example.com", "+15550000009", true, true);
    }

    public String createWithoutContact() throws Exception {
        return create(null, null, false, false);
    }

    public JsonNode view(String claim) throws Exception {
        return JSON.readTree(mvc.perform(get("/api/claims/" + claim)).andReturn().getResponse().getContentAsString());
    }

    public long version(String claim) throws Exception {
        return view(claim).get("version").asLong();
    }

    public ResultActions change(String claim, String to, String note, long version) throws Exception {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("toStatus", to);
        if (note != null) {
            body.put("note", note);
        }
        body.put("version", version);
        return mvc.perform(post("/api/claims/" + claim + "/status").header("X-Adjuster-Id", "adj-1")
                .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body)));
    }

    /** Moves the claim, supplying a note where the rules demand one. */
    public void move(String claim, String to) throws Exception {
        String note = (to.equals("Rejected") || to.equals("Awaiting Documents")) ? "because" : null;
        change(claim, to, note, version(claim)).andReturn();
    }
}
