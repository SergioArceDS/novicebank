package com.novicebank.account.domain.money;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class MoneyTest {

    private static final Currency USD = Currency.getInstance("USD");
    private static final Currency EUR = Currency.getInstance("EUR");

    @Test
    void normalizesTheScaleToTheCurrencyMinorUnit() {
        assertThat(new Money(new BigDecimal("500"), USD).toPlainString()).isEqualTo("500.00");
        assertThat(new Money(new BigDecimal("500.1000"), USD).toPlainString()).isEqualTo("500.10");
    }

    @Test
    void considersAmountsWithDifferentScaleEqual() {
        assertThat(new Money(new BigDecimal("1.5"), USD)).isEqualTo(new Money(new BigDecimal("1.50"), USD));
    }

    @Test
    void rejectsMoreDecimalsThanTheCurrencyAllows() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Money(new BigDecimal("1.001"), USD));
    }

    @Test
    void addsAndSubtractsInTheSameCurrency() {
        Money ten = new Money(BigDecimal.TEN, USD);
        Money three = new Money(new BigDecimal("3.25"), USD);

        assertThat(ten.plus(three).toPlainString()).isEqualTo("13.25");
        assertThat(ten.minus(three).toPlainString()).isEqualTo("6.75");
        assertThat(three.minus(ten).isNegative()).isTrue();
    }

    @Test
    void refusesToCombineCurrencies() {
        Money dollars = new Money(BigDecimal.ONE, USD);
        Money euros = new Money(BigDecimal.ONE, EUR);

        assertThatIllegalArgumentException().isThrownBy(() -> dollars.plus(euros));
        assertThatIllegalArgumentException().isThrownBy(() -> dollars.isGreaterThan(euros));
    }
}
