package com.insuretech.vendorstub;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Backs the vendor UI: what the vendor has received, and knobs to make it misbehave on demand. */
@RestController
@RequestMapping("/admin")
public class AdminController {

    public record ConfigUpdate(Double failureRate, Integer minLatencyMs, Integer maxLatencyMs) {
    }

    public record ConfigView(double failureRate, int minLatencyMs, int maxLatencyMs, int rateLimitPerSec) {
    }

    private final VendorStub stub;
    private final StubProperties props;

    public AdminController(VendorStub stub, StubProperties props) {
        this.stub = stub;
        this.props = props;
    }

    @GetMapping("/messages")
    public List<VendorStub.StoredMessage> messages() {
        return stub.messages();
    }

    @GetMapping("/config")
    public ConfigView config() {
        return view();
    }

    @PutMapping("/config")
    public ConfigView update(@RequestBody ConfigUpdate update) {
        double failureRate = update.failureRate() != null ? update.failureRate() : props.getFailureRate();
        int min = update.minLatencyMs() != null ? update.minLatencyMs() : props.getMinLatencyMs();
        int max = update.maxLatencyMs() != null ? update.maxLatencyMs() : props.getMaxLatencyMs();
        if (failureRate < 0 || failureRate > 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "failureRate must be between 0 and 1");
        }
        if (min < 0 || max < min) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "latency must satisfy 0 <= min <= max");
        }
        props.setFailureRate(failureRate);
        props.setMinLatencyMs(min);
        props.setMaxLatencyMs(max);
        return view();
    }

    @PostMapping("/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset() {
        stub.reset();
    }

    private ConfigView view() {
        return new ConfigView(props.getFailureRate(), props.getMinLatencyMs(), props.getMaxLatencyMs(),
                props.getRateLimitPerSec());
    }
}
