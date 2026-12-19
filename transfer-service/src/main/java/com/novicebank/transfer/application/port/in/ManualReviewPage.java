package com.novicebank.transfer.application.port.in;

import org.jspecify.annotations.Nullable;

import java.util.List;

public record ManualReviewPage(List<ManualReviewView> items, @Nullable ManualReviewPosition next) {

    public ManualReviewPage {
        items = List.copyOf(items);
    }
}
