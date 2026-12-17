package com.novicebank.transfer.infrastructure.out.http;

record EligibilityCheckBody(String sourceAccountId, String destinationAccountNumber, String amount,
                            String currency) {
}
