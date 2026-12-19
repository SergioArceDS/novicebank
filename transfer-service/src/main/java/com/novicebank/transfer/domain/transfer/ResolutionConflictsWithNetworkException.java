package com.novicebank.transfer.domain.transfer;

import com.novicebank.transfer.domain.shared.ConflictException;

import java.util.Objects;

public class ResolutionConflictsWithNetworkException extends ConflictException {

    private final String networkStatus;

    public ResolutionConflictsWithNetworkException(String networkStatus) {
        super("RESOLUTION_CONFLICTS_WITH_NETWORK",
                "The clearing network reports a definitive outcome that contradicts the decision.");
        this.networkStatus = Objects.requireNonNull(networkStatus, "networkStatus");
    }

    public String networkStatus() {
        return networkStatus;
    }
}
