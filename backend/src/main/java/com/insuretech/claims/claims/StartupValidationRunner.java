package com.insuretech.claims.claims;

import com.insuretech.claims.rules.StartupValidator;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Fails startup when a stored claim sits in a status the lifecycle rules no longer define. */
@Component
@Order(3)
public class StartupValidationRunner implements ApplicationRunner {

    private final ClaimRepository claims;
    private final StartupValidator validator;

    public StartupValidationRunner(ClaimRepository claims, StartupValidator validator) {
        this.claims = claims;
        this.validator = validator;
    }

    @Override
    public void run(ApplicationArguments args) {
        validator.validate(claims.distinctStatuses());
    }
}
