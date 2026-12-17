package com.novicebank.transfer.domain.transfer;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransferLimitsTest {

    private final TransferLimits limits = new TransferLimits(new BigDecimal("10000.00"));

    @Test
    void allowsAmountsUpToTheLimit() {
        assertThatCode(() -> limits.ensureAllowed(new BigDecimal("10000.00"))).doesNotThrowAnyException();
    }

    @Test
    void rejectsAmountsAboveTheLimit() {
        assertThatThrownBy(() -> limits.ensureAllowed(new BigDecimal("10000.01")))
                .isInstanceOf(TransferAmountLimitExceededException.class)
                .extracting("code").isEqualTo("TRANSFER_AMOUNT_LIMIT_EXCEEDED");
    }
}
