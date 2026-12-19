package com.novicebank.transfer.domain.transfer;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class ExternalAccountNumberTest {

    @ParameterizedTest
    @CsvSource({
            "400219, **0219",
            "40021937, ****1937",
            "12345678901234567890, ****************7890"
    })
    void masksEverythingButTheLastFourDigits(String value, String masked) {
        ExternalAccountNumber number = new ExternalAccountNumber(value);

        assertThat(number.masked()).isEqualTo(masked);
        assertThat(number).hasToString(masked);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "40021", "123456789012345678901", "4002193A", "4002 1937", "-4002193"})
    void refusesNumbersWithoutSixToTwentyDigits(String value) {
        assertThatIllegalArgumentException().isThrownBy(() -> new ExternalAccountNumber(value));
    }
}
