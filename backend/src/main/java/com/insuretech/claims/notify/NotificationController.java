package com.insuretech.claims.notify;

import com.insuretech.claims.claims.ClaimView;
import com.insuretech.claims.web.ActorRequiredException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @PostMapping("/api/notifications/{id}/retry")
    public ClaimView.NotificationView retry(@PathVariable String id,
                                            @RequestHeader(value = "X-Adjuster-Id", required = false) String actor) {
        return service.retry(id, ActorRequiredException.require(actor));
    }
}
