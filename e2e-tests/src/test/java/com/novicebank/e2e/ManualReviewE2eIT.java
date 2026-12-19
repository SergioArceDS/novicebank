package com.novicebank.e2e;

import com.novicebank.e2e.support.Operator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.net.http.HttpResponse;
import java.util.UUID;

import static com.novicebank.e2e.support.Customer.json;
import static org.assertj.core.api.Assertions.assertThat;

class ManualReviewE2eIT extends InterbankE2eTest {

    @Test
    void ca09_3_ca09_4_settlesTransfersTheNetworkNeverDecidedAsTheOperatorSays() {
        Operator oscar = environment.operator("oscar");
        UUID confirmedSource = alice.openAccountWith("1000.00");
        UUID discardedSource = alice.openAccountWith("1000.00");
        UUID confirmed = accept(alice.interbankTransfer(confirmedSource, BANK, externalAccount("9004"), "250.00",
                UUID.randomUUID()));
        UUID discarded = accept(alice.interbankTransfer(discardedSource, BANK, externalAccount("9004"), "250.00",
                UUID.randomUUID()));
        awaitStatus(alice, confirmed, "MANUAL_REVIEW");
        awaitStatus(alice, discarded, "MANUAL_REVIEW");
        assertThat(oscar.manualReviews()).extracting(review -> review.get("transferId").asString())
                .contains(confirmed.toString(), discarded.toString());

        HttpResponse<String> confirmation = oscar.resolve(confirmed, "CONFIRM",
                "Beneficiary bank confirmed the credit by phone.", UUID.randomUUID());

        assertThat(confirmation.statusCode()).as(confirmation.body()).isEqualTo(202);
        assertThat(json(confirmation).get("status").asString()).isEqualTo("CAPTURING");
        awaitStatus(alice, confirmed, "COMPLETED");
        assertThat(alice.balanceOf(confirmedSource)).isEqualTo("750.00");
        assertThat(alice.availableBalanceOf(confirmedSource)).isEqualTo("750.00");

        HttpResponse<String> discard = oscar.resolve(discarded, "DISCARD",
                "Beneficiary bank has no record of the payment.", UUID.randomUUID());

        assertThat(discard.statusCode()).as(discard.body()).isEqualTo(202);
        assertThat(json(discard).get("status").asString()).isEqualTo("RELEASING");
        JsonNode rejected = awaitStatus(alice, discarded, "REJECTED");
        assertThat(rejected.get("rejectionReason").asString()).isEqualTo("DISCARDED_BY_OPERATOR");
        assertThat(alice.balanceOf(discardedSource)).isEqualTo("1000.00");
        assertThat(alice.availableBalanceOf(discardedSource)).isEqualTo("1000.00");
        assertThat(oscar.manualReviews()).extracting(review -> review.get("transferId").asString())
                .doesNotContain(confirmed.toString(), discarded.toString());
    }
}
