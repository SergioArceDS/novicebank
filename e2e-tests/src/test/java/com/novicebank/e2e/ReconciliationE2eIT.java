package com.novicebank.e2e;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReconciliationE2eIT extends InterbankE2eTest {

    @Test
    void ca08_1_completesAPaymentWhoseAnswerWasLost() {
        UUID source = alice.openAccountWith("1000.00");

        UUID id = accept(alice.interbankTransfer(source, BANK, externalAccount("9002"), "250.00", UUID.randomUUID()));

        awaitLog("Transfer " + id + " is now CONFIRMATION_UNKNOWN after the network gave no answer");
        awaitStatus(alice, id, "COMPLETED");
        JsonNode payment = networkPayment(id);
        assertThat(payment.get("status").asString()).isEqualTo("ACCEPTED");
        assertThat(payment.get("deliveries").asInt()).isEqualTo(1);
        assertThat(alice.balanceOf(source)).isEqualTo("750.00");
        assertThat(alice.availableBalanceOf(source)).isEqualTo("750.00");
    }

    @Test
    void ca08_2_resendsAPaymentThatNeverReachedTheNetwork() {
        UUID source = alice.openAccountWith("1000.00");

        UUID id = accept(alice.interbankTransfer(source, BANK, externalAccount("9003"), "250.00", UUID.randomUUID()));

        awaitLog("Transfer " + id + " is now CONFIRMATION_UNKNOWN after the network gave no answer");
        awaitStatus(alice, id, "COMPLETED");
        JsonNode payment = networkPayment(id);
        assertThat(payment.get("status").asString()).isEqualTo("ACCEPTED");
        assertThat(payment.get("deliveries").asInt()).isEqualTo(2);
        assertThat(alice.balanceOf(source)).isEqualTo("750.00");
    }

    @Test
    void ca08_5_flagsForManualReviewWhenTheDeadlinePasses() {
        UUID source = alice.openAccountWith("1000.00");

        UUID id = accept(alice.interbankTransfer(source, BANK, externalAccount("9004"), "250.00", UUID.randomUUID()));

        awaitStatus(alice, id, "MANUAL_REVIEW");
        assertThat(alice.balanceOf(source)).isEqualTo("1000.00");
        assertThat(alice.availableBalanceOf(source)).isEqualTo("750.00");
        awaitLog("ALERT: transfer " + id + " reached its reconciliation deadline");
        assertThat(networkPayment(id).get("status").asString()).isEqualTo("PROCESSING");
    }
}
