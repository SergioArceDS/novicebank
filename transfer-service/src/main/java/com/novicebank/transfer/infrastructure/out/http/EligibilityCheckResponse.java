package com.novicebank.transfer.infrastructure.out.http;

import org.jspecify.annotations.Nullable;

record EligibilityCheckResponse(boolean eligible, @Nullable String reason) {
}
