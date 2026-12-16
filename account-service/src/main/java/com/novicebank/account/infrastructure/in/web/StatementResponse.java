package com.novicebank.account.infrastructure.in.web;

import org.jspecify.annotations.Nullable;

import java.util.List;

record StatementResponse(List<StatementEntryResponse> items, @Nullable String nextCursor) {
}
