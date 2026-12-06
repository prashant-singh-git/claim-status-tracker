package com.insuretech.claims.web;

/** Raised when a mutating request carries no usable {@code X-Adjuster-Id} header. */
public class ActorRequiredException extends RuntimeException {

    public ActorRequiredException() {
        super("The X-Adjuster-Id header is required (1 to 100 characters)");
    }

    public static String require(String header) {
        if (header == null || header.isBlank() || header.trim().length() > 100) {
            throw new ActorRequiredException();
        }
        return header.trim();
    }
}
