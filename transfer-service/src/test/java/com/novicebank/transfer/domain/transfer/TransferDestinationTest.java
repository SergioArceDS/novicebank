package com.novicebank.transfer.domain.transfer;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class TransferDestinationTest {

    @Test
    void describesAnInternalDestination() {
        TransferDestination destination = new TransferDestination.Internal(new AccountNumber("731904628559"));

        assertThat(destination.type()).isEqualTo(TransferType.INTERNAL);
        assertThat(destination.bankCode()).isNull();
        assertThat(destination.maskedAccountNumber()).isEqualTo("********8559");
    }

    @Test
    void describesAnInterbankDestinationWithoutRevealingTheNumber() {
        TransferDestination destination = new TransferDestination.Interbank(new BankCode("ACMEBK01"),
                new ExternalAccountNumber("40021937"));

        assertThat(destination.type()).isEqualTo(TransferType.INTERBANK);
        assertThat(destination.bankCode()).isEqualTo(new BankCode("ACMEBK01"));
        assertThat(destination.maskedAccountNumber()).isEqualTo("****1937");
        assertThat(destination.toString()).doesNotContain("40021937");
    }

    @Test
    void refusesNoviceBankAsTheBankOfAnInterbankDestination() {
        assertThatIllegalArgumentException().isThrownBy(() -> new TransferDestination.Interbank(BankCode.NOVICEBANK,
                new ExternalAccountNumber("731904628559")));
    }
}
