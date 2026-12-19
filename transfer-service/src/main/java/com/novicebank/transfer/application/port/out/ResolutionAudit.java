package com.novicebank.transfer.application.port.out;

public interface ResolutionAudit {

    void record(ResolutionAuditEvent event);
}
