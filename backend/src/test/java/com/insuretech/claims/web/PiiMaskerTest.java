package com.insuretech.claims.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PiiMaskerTest {

    @Test
    void masksEmailKeepingFirstLetterAndDomain() {
        assertThat(PiiMasker.mask("priya.n@example.com")).isEqualTo("p***@example.com");
        assertThat(PiiMasker.mask("a@b.co")).isEqualTo("a***@b.co");
    }

    @Test
    void masksPhoneKeepingLastFourDigits() {
        assertThat(PiiMasker.mask("+15550000001")).isEqualTo("***0001");
    }

    @Test
    void nullAndShortValues_areHandledSafely() {
        assertThat(PiiMasker.mask(null)).isNull();
        assertThat(PiiMasker.mask("123")).isEqualTo("***");
    }
}
