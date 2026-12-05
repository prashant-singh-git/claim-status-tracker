package com.insuretech.claims.claims;

public class ClaimNotFoundException extends RuntimeException {

    public ClaimNotFoundException(String claimNumber) {
        super("Claim not found: " + claimNumber);
    }
}
