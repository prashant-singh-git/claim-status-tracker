package com.insuretech.claims.rules;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "status_transition",
        uniqueConstraints = @UniqueConstraint(columnNames = {"from_status", "to_status"}))
public class StatusTransition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "from_status", nullable = false)
    private String fromStatus;
    @Column(name = "to_status", nullable = false)
    private String toStatus;
    private boolean requiresNote;
    @Column(name = "notify_customer")
    private boolean notifyCustomer;
    private String templateKey;

    protected StatusTransition() {
    }

    public StatusTransition(String fromStatus, String toStatus) {
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
    }

    public Long getId() { return id; }
    public String getFromStatus() { return fromStatus; }
    public String getToStatus() { return toStatus; }
    public boolean isRequiresNote() { return requiresNote; }
    public void setRequiresNote(boolean requiresNote) { this.requiresNote = requiresNote; }
    public boolean isNotifyCustomer() { return notifyCustomer; }
    public void setNotifyCustomer(boolean notifyCustomer) { this.notifyCustomer = notifyCustomer; }
    public String getTemplateKey() { return templateKey; }
    public void setTemplateKey(String templateKey) { this.templateKey = templateKey; }
}
