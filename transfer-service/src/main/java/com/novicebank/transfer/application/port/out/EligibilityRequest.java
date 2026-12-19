package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.domain.transfer.AccountNumber;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

public record EligibilityRequest(UUID sourceAccountId, @Nullable AccountNumber destinationAccountNumber,
                                 BigDecimal amount, String currency) {
}
