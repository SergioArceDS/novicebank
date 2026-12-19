package com.novicebank.transfer.infrastructure.in.web;

import com.novicebank.transfer.application.port.in.ResolutionView;

import java.time.Instant;
import java.util.UUID;

record ResolutionResponse(UUID transferId, String decision, String status, Instant resolvedAt) {

    static ResolutionResponse from(ResolutionView view) {
        return new ResolutionResponse(view.transferId(), view.decision(), view.status(), view.resolvedAt());
    }
}
