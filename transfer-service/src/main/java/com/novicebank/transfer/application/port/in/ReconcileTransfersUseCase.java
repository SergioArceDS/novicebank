package com.novicebank.transfer.application.port.in;

import java.time.Duration;
import java.util.UUID;
import java.util.function.Consumer;

public interface ReconcileTransfersUseCase {

    int reconcileDue(int batchSize, Duration claimLease, Consumer<UUID> onEscalatedToManualReview);
}
