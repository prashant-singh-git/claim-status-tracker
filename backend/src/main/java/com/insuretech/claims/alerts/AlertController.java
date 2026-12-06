package com.insuretech.claims.alerts;

import com.insuretech.claims.web.ActorRequiredException;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AlertController {

    private final AlertService service;

    public AlertController(AlertService service) {
        this.service = service;
    }

    @GetMapping("/api/alerts")
    public List<AlertService.AlertSummary> list(@RequestParam(defaultValue = "OPEN") AlertState state) {
        return service.list(state);
    }

    @PostMapping("/api/alerts/{id}/acknowledge")
    public AlertService.AlertSummary acknowledge(@PathVariable String id,
                                                 @RequestHeader(value = "X-Adjuster-Id", required = false) String actor) {
        return service.acknowledge(id, ActorRequiredException.require(actor));
    }
}
