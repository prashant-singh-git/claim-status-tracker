package com.insuretech.claims.claims;

import com.insuretech.claims.web.ActorRequiredException;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/claims")
public class ClaimController {

    private final ClaimService service;

    public ClaimController(ClaimService service) {
        this.service = service;
    }

    @GetMapping
    public List<ClaimSummary> list(@RequestParam(required = false) String q) {
        return service.list(q);
    }

    @GetMapping("/{claimNumber}")
    public ClaimView get(@PathVariable String claimNumber) {
        return service.get(claimNumber);
    }

    @PostMapping("/{claimNumber}/status")
    public ClaimView changeStatus(
            @PathVariable String claimNumber,
            @Valid @RequestBody ChangeStatusRequest request,
            @RequestHeader(value = "X-Adjuster-Id", required = false) String actor,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        return service.changeStatus(claimNumber, request, ActorRequiredException.require(actor), correlationId);
    }

    @PostMapping
    public ResponseEntity<ClaimView> create(
            @Valid @RequestBody CreateClaimRequest request,
            @RequestHeader(value = "X-Adjuster-Id", required = false) String actor,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {
        ClaimView view = service.create(request, ActorRequiredException.require(actor), correlationId);
        return ResponseEntity.created(URI.create("/api/claims/" + view.claimNumber())).body(view);
    }
}
