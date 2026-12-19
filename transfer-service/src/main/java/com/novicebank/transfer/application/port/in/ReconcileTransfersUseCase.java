package com.novicebank.transfer.application.port.in;

import java.time.Duration;

public interface ReconcileTransfersUseCase {

    ReconciliationRound reconcileDue(int batchSize, Duration claimLease);
}
