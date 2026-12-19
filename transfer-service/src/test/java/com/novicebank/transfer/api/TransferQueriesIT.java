package com.novicebank.transfer.api;

import com.novicebank.transfer.api.support.ApiIntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

class TransferQueriesIT extends ApiIntegrationTest {

    @Test
    void ca06_1_returnsACompletedTransfer() {
        String alice = newCustomer();
        UUID id = completedTransfer(alice);

        MvcTestResult result = get(alice, TRANSFERS + "/" + id);

        assertThat(result).hasStatus(200).doesNotContainHeader("Retry-After");
        JsonNode transfer = body(result);
        assertThat(transfer.get("id").asString()).isEqualTo(id.toString());
        assertThat(transfer.get("type").asString()).isEqualTo("INTERNAL");
        assertThat(transfer.get("status").asString()).isEqualTo("COMPLETED");
        assertThat(transfer.get("destinationAccountNumber").asString()).isEqualTo(MASKED_DESTINATION);
        assertThat(transfer.get("amount").asString()).isEqualTo("150.00");
        assertThat(transfer.get("currency").asString()).isEqualTo("USD");
        assertThat(transfer.get("completedAt").asString()).isEqualTo(POSTED_AT.toString());
        assertThat(transfer.has("rejectionReason")).isFalse();
        assertThat(result).bodyText().doesNotContain(DESTINATION);
    }

    @Test
    void ca06_2_returnsARejectedTransferWithItsReason() {
        String alice = newCustomer();
        UUID id = rejectedTransfer(alice, "INSUFFICIENT_FUNDS");

        MvcTestResult result = get(alice, TRANSFERS + "/" + id);

        assertThat(result).hasStatus(200).doesNotContainHeader("Retry-After");
        JsonNode transfer = body(result);
        assertThat(transfer.get("status").asString()).isEqualTo("REJECTED");
        assertThat(transfer.get("rejectionReason").asString()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(transfer.get("completedAt").asString()).isEqualTo(POSTED_AT.toString());
    }

    @Test
    void ca06_3_asksTheClientToRetryWhileTheTransferIsPending() {
        String alice = newCustomer();
        UUID id = createTransfer(alice, UUID.randomUUID(), "10.00");

        MvcTestResult result = get(alice, TRANSFERS + "/" + id);

        assertThat(result).hasStatus(200).hasHeader("Retry-After", "1");
        JsonNode transfer = body(result);
        assertThat(transfer.get("status").asString()).isEqualTo("PENDING");
        assertThat(transfer.has("completedAt")).isFalse();
    }

    @Test
    void uc07_returnsAnInterbankTransferWithItsBankAndTheMaskedNumber() {
        String alice = newCustomer();
        UUID id = createInterbankTransfer(alice, UUID.randomUUID(), "250.00");

        MvcTestResult result = get(alice, TRANSFERS + "/" + id);

        assertThat(result).hasStatus(200).hasHeader("Retry-After", "1");
        JsonNode transfer = body(result);
        assertThat(transfer.get("type").asString()).isEqualTo("INTERBANK");
        assertThat(transfer.get("destinationBankCode").asString()).isEqualTo(BANK_CODE);
        assertThat(transfer.get("destinationAccountNumber").asString()).isEqualTo(MASKED_EXTERNAL_DESTINATION);
        assertThat(result).bodyText().doesNotContain(EXTERNAL_DESTINATION);
    }

    @ParameterizedTest
    @CsvSource({"FUNDS_RESERVED, 1", "CAPTURING, 1", "RELEASING, 1", "CONFIRMATION_UNKNOWN, 10"})
    void uc07_asksTheClientToRetryWhileTheSagaIsInProgress(String status, String retryAfter) {
        String alice = newCustomer();
        UUID id = createInterbankTransfer(alice, UUID.randomUUID(), "250.00");
        forceStatus(id, status, status.equals("RELEASING") ? "BENEFICIARY_ACCOUNT_NOT_FOUND" : null);

        assertThat(get(alice, TRANSFERS + "/" + id)).hasStatus(200).hasHeader("Retry-After", retryAfter)
                .bodyJson().extractingPath("$.status").isEqualTo(status);
    }

    @Test
    void uc07_doesNotAskToRetryATransferThatWaitsForAnOperator() {
        String alice = newCustomer();
        UUID id = createInterbankTransfer(alice, UUID.randomUUID(), "250.00");
        forceStatus(id, "MANUAL_REVIEW", null);

        assertThat(get(alice, TRANSFERS + "/" + id)).hasStatus(200).doesNotContainHeader("Retry-After");
        assertThat(get(alice, TRANSFERS + "?status=MANUAL_REVIEW")).hasStatus(200)
                .bodyJson().extractingPath("$.items[0].id").isEqualTo(id.toString());
    }

    @Test
    void ca06_4_hidesTransfersOfOtherCustomersAsIfTheyDidNotExist() {
        UUID bobsTransfer = createTransfer(newCustomer(), UUID.randomUUID(), "10.00");
        String alice = newCustomer();

        MvcTestResult foreign = get(alice, TRANSFERS + "/" + bobsTransfer);
        MvcTestResult unknown = get(alice, TRANSFERS + "/" + UUID.randomUUID());

        assertThat(foreign).hasStatus(404).bodyJson().extractingPath("$.code").isEqualTo("TRANSFER_NOT_FOUND");
        assertThat(unknown).hasStatus(404).bodyJson().extractingPath("$.code").isEqualTo("TRANSFER_NOT_FOUND");
        assertThat(body(foreign).get("detail")).isEqualTo(body(unknown).get("detail"));
    }

    @Test
    void rejectsATransferIdThatIsNotAUuid() {
        assertThat(get(newCustomer(), TRANSFERS + "/not-a-uuid"))
                .hasStatus(400)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("transferId");
    }

    @Test
    void ca06_5_filtersTheHistoryByStatusFromNewestToOldest() {
        String alice = newCustomer();
        List<UUID> rejected = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            clock.advance(Duration.ofSeconds(1));
            if (i % 2 == 1) {
                rejected.add(rejectedTransfer(alice, "INSUFFICIENT_FUNDS"));
            } else {
                completedTransfer(alice);
            }
        }

        MvcTestResult result = get(alice, TRANSFERS + "?status=REJECTED");

        assertThat(result).hasStatus(200);
        assertThat(ids(body(result))).containsExactly(rejected.get(1), rejected.get(0));
        assertThat(body(result).has("nextCursor")).isFalse();
    }

    @Test
    void ca06_6_theRecipientDoesNotSeeTheOrderInItsHistory() {
        String bob = newCustomer();
        createTransfer(newCustomer(), UUID.randomUUID(), "10.00");

        MvcTestResult result = get(bob, TRANSFERS);

        assertThat(result).hasStatus(200);
        assertThat(ids(body(result))).isEmpty();
    }

    @Test
    void rf06_5_pagesThroughTheHistoryWithoutGapsOrRepeats() {
        String alice = newCustomer();
        List<UUID> created = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            clock.advance(Duration.ofSeconds(1));
            created.add(createTransfer(alice, UUID.randomUUID(), "10.00"));
        }
        List<UUID> tied = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            tied.add(createTransfer(alice, UUID.randomUUID(), "10.00"));
        }
        created.addAll(tied);
        jdbc.sql("""
                        UPDATE transfer SET created_at = (SELECT max(created_at) FROM transfer WHERE id IN (:ids))
                        WHERE id IN (:ids)
                        """)
                .param("ids", tied).update();
        createTransfer(newCustomer(), UUID.randomUUID(), "10.00");

        List<UUID> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            MvcTestResult page = get(alice, TRANSFERS + "?limit=2" + (cursor == null ? "" : "&cursor=" + cursor));
            assertThat(page).hasStatus(200);
            JsonNode body = body(page);
            seen.addAll(ids(body));
            cursor = body.has("nextCursor") ? body.get("nextCursor").asString() : null;
            pages++;
        } while (cursor != null);

        assertThat(pages).isEqualTo(3);
        assertThat(seen).containsExactlyInAnyOrderElementsOf(created).doesNotHaveDuplicates();
        assertThat(seen.subList(3, 6)).containsExactly(created.get(2), created.get(1), created.get(0));
        assertThat(seen.subList(0, 3)).isSortedAccordingTo(
                Comparator.comparing(UUID::toString, Comparator.reverseOrder()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"status=DONE", "status=completed", "limit=0", "limit=101", "limit=ten",
            "cursor=not-a-cursor", "cursor=e30", "cursor=eyJ0IjoiMjAyNiIsImkiOiJ4In0"})
    void rf06_7_rejectsInvalidHistoryParameters(String query) {
        String field = query.substring(0, query.indexOf('='));

        assertThat(get(newCustomer(), TRANSFERS + "?" + query))
                .hasStatus(400)
                .bodyJson().extractingPath("$.code").isEqualTo("VALIDATION_FAILED");
        assertThat(body(get(newCustomer(), TRANSFERS + "?" + query)).get("errors").get(0).get("field").asString())
                .isEqualTo(field);
    }

    @Test
    void rejectsAnOversizedCursor() {
        String cursor = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("x".repeat(200).getBytes(StandardCharsets.UTF_8));

        assertThat(get(newCustomer(), TRANSFERS + "?cursor=" + cursor))
                .hasStatus(400)
                .bodyJson().extractingPath("$.errors[0].field").isEqualTo("cursor");
    }

    @Test
    void requiresAuthentication() {
        assertThat(mvc.get().uri(TRANSFERS).exchange()).hasStatus(401);
        assertThat(mvc.get().uri(TRANSFERS + "/" + UUID.randomUUID()).exchange()).hasStatus(401);
    }

    private MvcTestResult get(String subject, String uri) {
        return mvc.get().uri(uri).with(customer(subject)).exchange();
    }

    private static List<UUID> ids(JsonNode page) {
        return StreamSupport.stream(page.get("items").spliterator(), false)
                .map(item -> UUID.fromString(item.get("id").asString()))
                .toList();
    }
}
