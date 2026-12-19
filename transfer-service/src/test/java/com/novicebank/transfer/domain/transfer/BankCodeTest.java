package com.novicebank.transfer.domain.transfer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class BankCodeTest {

    @ParameterizedTest
    @ValueSource(strings = {"ACMEBK01", "GLOBBK02", "NORDBKAA"})
    void acceptsAnEightCharacterBic(String value) {
        assertThat(new BankCode(value).value()).isEqualTo(value);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "ACMEBK0", "ACMEBK012", "acmebk01", "ACME1K01", "ACMEBK0-"})
    void refusesAnythingElse(String value) {
        assertThatIllegalArgumentException().isThrownBy(() -> new BankCode(value));
    }

    @Test
    void recognisesTheCodeOfNoviceBank() {
        assertThat(new BankCode("NOVBNK01").isNoviceBank()).isTrue();
        assertThat(new BankCode("ACMEBK01").isNoviceBank()).isFalse();
    }
}
