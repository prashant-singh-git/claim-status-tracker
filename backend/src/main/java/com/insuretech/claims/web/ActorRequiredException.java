package com.insuretech.claims.web;

/** Raised when a mutating request carries no usable {@code X-Adjuster-Id} header. */
public class ActorRequiredException extends RuntimeException {

    public ActorRequiredException() {
        super("The X-Adjuster-Id header is required");
    }

    public static String require(String header) {
        if (header == null || header.isBlank()) {
            throw new ActorRequiredException();
        }
        return header.trim();
    }
}
