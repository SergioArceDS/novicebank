package com.novicebank.transfer.application.port.out;

public interface TransferEligibilityChecker {

    EligibilityResult check(EligibilityRequest request);
}
