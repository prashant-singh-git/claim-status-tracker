package com.insuretech.claims.claims;

import jakarta.validation.constraints.NotBlank;

public record CreateClaimRequest(
        @NotBlank String customerName,
        String email,
        String phone,
        boolean emailOptIn,
        boolean smsOptIn,
        String description) {
}
