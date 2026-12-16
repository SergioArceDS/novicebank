package com.novicebank.account.domain.account;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;

class AccountNumberTest {

    private static final Random RANDOM = new Random(42);

    @ParameterizedTest
    @ValueSource(strings = {"482019375518", "731904628559"})
    void acceptsNumbersWithAValidCheckDigit(String value) {
        assertThatNoException().isThrownBy(() -> new AccountNumber(value));
    }

    @ParameterizedTest
    @ValueSource(strings = {"731904628558", "48201937551", "4820193755180", "48201937551A", ""})
    void rejectsMalformedNumbersOrWrongCheckDigits(String value) {
        assertThatIllegalArgumentException().isThrownBy(() -> new AccountNumber(value));
    }

    @RepeatedTest(200)
    void generatesTwelveDigitNumbersThatPassTheLuhnCheck() {
        AccountNumber number = AccountNumber.random(RANDOM);

        assertThat(number.value()).hasSize(12).containsOnlyDigits().doesNotStartWith("0");
        assertThatNoException().isThrownBy(() -> new AccountNumber(number.value()));
    }

    @Test
    void masksAllButTheLastFourDigits() {
        AccountNumber number = new AccountNumber("731904628559");

        assertThat(number.masked()).isEqualTo("********8559");
        assertThat(number).hasToString("********8559");
    }
}
