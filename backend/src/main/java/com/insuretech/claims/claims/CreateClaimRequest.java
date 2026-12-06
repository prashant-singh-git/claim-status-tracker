package com.insuretech.claims.claims;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateClaimRequest(
        @NotBlank @Size(max = 200) String customerName,
        @Size(max = 254) String email,
        @Size(max = 30) String phone,
        boolean emailOptIn,
        boolean smsOptIn,
        @Size(max = 2000) String description) {
}
