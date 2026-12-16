package com.novicebank.account.application.port.in;

import org.jspecify.annotations.Nullable;

import java.util.List;

public record StatementPage(List<StatementEntryView> items, @Nullable Long nextBeforeSequence) {

    public StatementPage {
        items = List.copyOf(items);
    }
}
