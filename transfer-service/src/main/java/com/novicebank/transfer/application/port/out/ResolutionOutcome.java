package com.novicebank.transfer.application.port.out;

public enum ResolutionOutcome {
    APPLIED,
    CONFLICTS_WITH_NETWORK,
    NOT_IN_MANUAL_REVIEW,
    TRANSFER_NOT_FOUND
}
