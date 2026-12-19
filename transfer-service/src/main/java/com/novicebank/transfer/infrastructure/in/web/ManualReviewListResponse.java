package com.novicebank.transfer.infrastructure.in.web;

import org.jspecify.annotations.Nullable;

import java.util.List;

record ManualReviewListResponse(List<ManualReviewResponse> items, @Nullable String nextCursor) {
}
