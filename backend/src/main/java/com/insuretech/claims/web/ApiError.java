package com.insuretech.claims.web;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Uniform error body. {@code current} carries the claim as it is now on a 409 conflict. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(String code, String message, Object current) {

    public ApiError(String code, String message) {
        this(code, message, null);
    }
}
