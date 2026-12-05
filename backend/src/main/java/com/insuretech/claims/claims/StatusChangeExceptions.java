package com.insuretech.claims.claims;

/** Business-rule failures of a status change, each mapped to an HTTP status by ApiExceptionHandler. */
public final class StatusChangeExceptions {

    private StatusChangeExceptions() {
    }

    public static class InvalidTransitionException extends RuntimeException {
        public InvalidTransitionException(String from, String to) {
            super("A claim in '" + from + "' cannot move to '" + to + "'");
        }
    }

    public static class NoteRequiredException extends RuntimeException {
        public NoteRequiredException(String to) {
            super("A note for the customer is required when moving to '" + to + "'");
        }
    }

    public static class UnknownStatusException extends RuntimeException {
        public UnknownStatusException(String status) {
            super("Unknown status: " + status);
        }
    }

    public static class VersionConflictException extends RuntimeException {
        private final transient ClaimView current;

        public VersionConflictException(ClaimView current) {
            super("Someone else has updated this claim");
            this.current = current;
        }

        public ClaimView current() {
            return current;
        }
    }
}
