package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.domain.transfer.AccountNumber;

import java.math.BigDecimal;
import java.util.UUID;

public record EligibilityRequest(UUID sourceAccountId, AccountNumber destinationAccountNumber, BigDecimal amount,
                                 String currency) {
}
