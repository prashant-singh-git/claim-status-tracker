package com.insuretech.claims.claims;

import jakarta.validation.constraints.NotNull;

/** {@code version} is the claim version the adjuster saw; a mismatch is a 409 conflict. */
public record ChangeStatusRequest(String toStatus, String note, @NotNull Long version) {
}
