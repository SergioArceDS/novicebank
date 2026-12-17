package com.novicebank.transfer.application.port.in;

import java.util.List;
import java.util.UUID;

public record StuckTransfers(long count, List<UUID> oldest) {

    public StuckTransfers {
        oldest = List.copyOf(oldest);
    }
}
