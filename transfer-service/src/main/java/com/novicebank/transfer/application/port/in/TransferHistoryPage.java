package com.novicebank.transfer.application.port.in;

import org.jspecify.annotations.Nullable;

import java.util.List;

public record TransferHistoryPage(List<TransferView> items, @Nullable TransferPosition next) {

    public TransferHistoryPage {
        items = List.copyOf(items);
    }
}
