package com.novicebank.transfer.domain.transfer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class AccountNumberTest {

    @Test
    void acceptsANumberWithAValidCheckDigit() {
        assertThat(new AccountNumber("731904628559").value()).isEqualTo("731904628559");
    }

    @ParameterizedTest
    @ValueSource(strings = {"731904628558", "73190462855", "7319046285590", "73190462855a"})
    void rejectsMalformedNumbers(String value) {
        assertThatIllegalArgumentException().isThrownBy(() -> new AccountNumber(value));
    }

    @Test
    void showsOnlyTheLastFourDigits() {
        AccountNumber number = new AccountNumber("731904628559");

        assertThat(number.masked()).isEqualTo("********8559");
        assertThat(number).hasToString("********8559");
    }
}
