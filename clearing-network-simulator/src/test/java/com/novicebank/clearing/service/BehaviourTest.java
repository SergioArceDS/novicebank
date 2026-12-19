package com.novicebank.clearing.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class BehaviourTest {

    @ParameterizedTest
    @CsvSource({
            "40029001, REJECT_ACCOUNT_NOT_FOUND",
            "40029002, LOSE_RESPONSE",
            "4002000009003, DROP_FIRST_DELIVERY",
            "409004, STAY_PROCESSING",
            "40029005, UNAVAILABLE",
            "40021937, ACCEPT",
            "90010000, ACCEPT"
    })
    void isChosenByTheLastFourDigitsOfTheAccount(String accountNumber, Behaviour expected) {
        assertThat(Behaviour.forAccount(accountNumber)).isEqualTo(expected);
    }
}
