package com.novicebank.transfer.application.port.in;

import org.jspecify.annotations.Nullable;

public record ManualReviewListRequest(int limit, @Nullable ManualReviewPosition after) {
}
