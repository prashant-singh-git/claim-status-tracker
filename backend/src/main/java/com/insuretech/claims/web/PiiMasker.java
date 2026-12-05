package com.insuretech.claims.web;

/** Masks contact details so they can be shown to adjusters and written to logs without exposing PII. */
public final class PiiMasker {

    private PiiMasker() {
    }

    public static String mask(String value) {
        if (value == null) {
            return null;
        }
        int at = value.indexOf('@');
        if (at > 0) {
            return value.charAt(0) + "***" + value.substring(at);
        }
        return value.length() > 4 ? "***" + value.substring(value.length() - 4) : "***";
    }
}
