package com.insuretech.vendorstub;

import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MessageController {

    private final VendorStub stub;

    public MessageController(VendorStub stub) {
        this.stub = stub;
    }

    @PostMapping("/messages")
    public ResponseEntity<Map<String, Object>> send(
            @RequestBody VendorStub.MessageRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        if (isBlank(request.recipient()) || isBlank(request.template())) {
            return ResponseEntity.badRequest().body(Map.of("error", "recipient and template are required"));
        }
        VendorStub.Outcome outcome = stub.accept(request, isBlank(idempotencyKey) ? null : idempotencyKey);
        if (outcome instanceof VendorStub.Accepted accepted) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("messageId", accepted.messageId()));
        }
        if (outcome instanceof VendorStub.RateLimited limited) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, String.valueOf(limited.retryAfterSeconds()))
                    .body(Map.of("error", "rate limit exceeded"));
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", "temporarily unavailable"));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
