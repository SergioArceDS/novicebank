package com.novicebank.account.domain.account;

import org.junit.jupiter.api.Test;

import java.util.Currency;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountOpeningPolicyTest {

    private final AccountOpeningPolicy policy = new AccountOpeningPolicy(
            Set.of(Currency.getInstance("USD"), Currency.getInstance("EUR")), 5);

    @Test
    void resolvesSupportedCurrencies() {
        assertThat(policy.supportedCurrency("EUR")).isEqualTo(Currency.getInstance("EUR"));
    }

    @Test
    void rejectsUnsupportedOrUnknownCurrencies() {
        assertThatThrownBy(() -> policy.supportedCurrency("JPY"))
                .isInstanceOf(UnsupportedCurrencyException.class)
                .extracting("code").isEqualTo("UNSUPPORTED_CURRENCY");
        assertThatThrownBy(() -> policy.supportedCurrency("XYZ"))
                .isInstanceOf(UnsupportedCurrencyException.class);
    }

    @Test
    void allowsOpeningUntilTheLimit() {
        assertThatNoException().isThrownBy(() -> policy.ensureCanOpenAnother(4));
        assertThatThrownBy(() -> policy.ensureCanOpenAnother(5))
                .isInstanceOf(AccountLimitReachedException.class)
                .extracting("code").isEqualTo("ACCOUNT_LIMIT_REACHED");
    }
}
