package com.novicebank.account.domain.transfer;

public enum TransferRejectionReason {
    SOURCE_ACCOUNT_NOT_FOUND,
    DESTINATION_ACCOUNT_NOT_FOUND,
    ACCOUNT_NOT_ACTIVE,
    SAME_ACCOUNT,
    CURRENCY_MISMATCH,
    INSUFFICIENT_FUNDS
}
