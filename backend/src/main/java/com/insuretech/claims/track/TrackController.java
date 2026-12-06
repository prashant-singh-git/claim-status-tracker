package com.insuretech.claims.track;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Customer-facing endpoints. The tracking code is the only credential, as in the brief (auth is out of scope). */
@RestController
public class TrackController {

    private final TrackService service;
    private final TrackEventHub hub;

    public TrackController(TrackService service, TrackEventHub hub) {
        this.service = service;
        this.hub = hub;
    }

    @GetMapping("/api/track/{code}")
    public TrackView track(@PathVariable String code) {
        return service.view(code);
    }

    @GetMapping("/api/track/{code}/events")
    public SseEmitter events(@PathVariable String code) {
        service.requireExists(code); // unknown code: a normal 404, never an open stream
        return hub.subscribe(code);
    }
}
