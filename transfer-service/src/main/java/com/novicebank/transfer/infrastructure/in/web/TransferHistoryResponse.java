package com.novicebank.transfer.infrastructure.in.web;

import org.jspecify.annotations.Nullable;

import java.util.List;

record TransferHistoryResponse(List<TransferResponse> items, @Nullable String nextCursor) {
}
