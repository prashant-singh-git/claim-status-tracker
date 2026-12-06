package com.insuretech.claims.notify;

import com.insuretech.claims.claims.ClaimView;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notifications;
    private final Clock clock;

    public NotificationService(NotificationRepository notifications, Clock clock) {
        this.notifications = notifications;
        this.clock = clock;
    }

    /** Puts a FAILED notification back in the queue with a fresh attempt budget. */
    public ClaimView.NotificationView retry(String id, String actor) {
        if (!notifications.existsById(id)) {
            throw new NotificationNotFoundException(id);
        }
        if (notifications.requeueFailed(id, clock.instant()) == 0) {
            throw new NotRetryableException(id);
        }
        log.info("Notification {} re-queued by {}", id, actor);
        return ClaimView.NotificationView.from(notifications.findById(id).orElseThrow());
    }

    public static class NotificationNotFoundException extends RuntimeException {
        public NotificationNotFoundException(String id) {
            super("No notification " + id);
        }
    }

    public static class NotRetryableException extends RuntimeException {
        public NotRetryableException(String id) {
            super("Notification " + id + " is not in FAILED state, so it cannot be retried");
        }
    }
}
