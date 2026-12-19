package com.novicebank.transfer.infrastructure.out.http;

import org.jspecify.annotations.Nullable;

record EligibilityCheckBody(String sourceAccountId, @Nullable String destinationAccountNumber, String amount,
                            String currency) {
}
