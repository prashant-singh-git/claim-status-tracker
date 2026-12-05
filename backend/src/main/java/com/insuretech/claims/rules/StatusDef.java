package com.insuretech.claims.rules;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "status_def")
public class StatusDef {

    @Id
    private String code;
    private String displayName;
    @Column(length = 1000)
    private String customerMessage;
    @Column(length = 1000)
    private String nextSteps;
    private boolean terminal;

    protected StatusDef() {
    }

    public StatusDef(String code) {
        this.code = code;
    }

    public String getCode() { return code; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public String getCustomerMessage() { return customerMessage; }
    public void setCustomerMessage(String customerMessage) { this.customerMessage = customerMessage; }
    public String getNextSteps() { return nextSteps; }
    public void setNextSteps(String nextSteps) { this.nextSteps = nextSteps; }
    public boolean isTerminal() { return terminal; }
    public void setTerminal(boolean terminal) { this.terminal = terminal; }
}
