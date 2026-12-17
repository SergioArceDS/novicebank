package com.novicebank.account.application.port.in;

public interface CheckTransferEligibilityQuery {

    TransferEligibility check(TransferEligibilityRequest request);
}
