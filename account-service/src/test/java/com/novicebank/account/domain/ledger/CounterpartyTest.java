package com.novicebank.account.domain.ledger;

import com.novicebank.account.domain.account.AccountNumber;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class CounterpartyTest {

    @Test
    void masksAnInternalAccountNumber() {
        assertThat(new Counterparty.Internal(new AccountNumber("482019375518")).maskedAccountNumber())
                .isEqualTo("********5518");
    }

    @Test
    void acceptsAnExternalAccountThatIsAlreadyMasked() {
        assertThat(new Counterparty.External("ACMEBK01", "****1937").maskedAccountNumber()).isEqualTo("****1937");
    }

    @ParameterizedTest
    @CsvSource({
            "ACMEBK01, 40021937",
            "ACMEBK01, *1937",
            "ACMEBK01, *****************1937",
            "acmebk01, ****1937",
            "ACMEBK, ****1937",
            "ACME1K01, ****1937"
    })
    void rejectsAFullNumberOrAMalformedBankCode(String bankCode, String number) {
        assertThatIllegalArgumentException().isThrownBy(() -> new Counterparty.External(bankCode, number));
    }
}
