package com.insuretech.claims.claims;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** {@code version} is the claim version the adjuster saw; a mismatch is a 409 conflict. */
public record ChangeStatusRequest(String toStatus, @Size(max = 1000) String note, @NotNull Long version) {
}
