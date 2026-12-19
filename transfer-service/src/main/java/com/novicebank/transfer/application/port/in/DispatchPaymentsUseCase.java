package com.novicebank.transfer.application.port.in;

import java.time.Duration;

public interface DispatchPaymentsUseCase {

    int dispatchDue(int batchSize, Duration claimLease);
}
