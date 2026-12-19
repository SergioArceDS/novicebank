package com.novicebank.transfer.api;

import com.novicebank.transfer.api.support.ApiIntegrationTest;
import com.novicebank.transfer.infrastructure.config.security.KeycloakRealmRoleConverter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.novicebank.transfer.api.support.ClearingNetworkStub.accepted;
import static com.novicebank.transfer.api.support.ClearingNetworkStub.processing;
import static com.novicebank.transfer.api.support.ClearingNetworkStub.rejected;
import static com.novicebank.transfer.api.support.ClearingNetworkStub.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

@ExtendWith(OutputCaptureExtension.class)
class ManualReviewIT extends ApiIntegrationTest {

    private static final String MANUAL_REVIEWS = "/api/v1/manual-reviews";
    private static final String NOTE = "ACME confirms by phone that the payment was never credited.";
    private static final Instant LONG_AGO = Instant.parse("1990-01-01T00:00:00Z");

    @Test
    void ca09_1_listsEveryCustomersManualReviewsFromTheOldestWithMaskedAccountNumbers() {
        UUID alices = manualReviewTransfer("alice-" + UUID.randomUUID(), LONG_AGO.plusSeconds(1));
        UUID bobs = manualReviewTransfer("bob-" + UUID.randomUUID(), LONG_AGO.plusSeconds(2));

        List<JsonNode> items = allManualReviews(newOperator(), 1);

        List<UUID> ids = items.stream().map(item -> UUID.fromString(item.get("transferId").asString())).toList();
        assertThat(ids).containsSubsequence(alices, bobs);
        JsonNode alicesItem = items.get(ids.indexOf(alices));
        assertThat(fieldNames(alicesItem)).containsExactlyInAnyOrder("transferId", "amount", "currency",
                "destinationBankCode", "destinationAccountNumber", "createdAt", "manualReviewSince",
                "reconciliationAttempts", "lastNetworkStatus");
        assertThat(alicesItem.get("amount").asString()).isEqualTo("150.00");
        assertThat(alicesItem.get("currency").asString()).isEqualTo("USD");
        assertThat(alicesItem.get("destinationBankCode").asString()).isEqualTo(BANK_CODE);
        assertThat(alicesItem.get("destinationAccountNumber").asString()).isEqualTo(MASKED_EXTERNAL_DESTINATION);
        assertThat(alicesItem.get("manualReviewSince").asString()).isEqualTo(LONG_AGO.plusSeconds(1).toString());
        assertThat(alicesItem.get("reconciliationAttempts").asInt()).isEqualTo(12);
        assertThat(alicesItem.get("lastNetworkStatus").asString()).isEqualTo("PROCESSING");
    }

    @Test
    void rf09_1_rejectsAnInvalidCursorOrLimit() {
        assertThat(mvc.get().uri(MANUAL_REVIEWS + "?cursor=not-a-cursor").with(operator(newOperator())))
                .hasStatus(400);
        assertThat(mvc.get().uri(MANUAL_REVIEWS + "?limit=0").with(operator(newOperator()))).hasStatus(400);
        assertThat(mvc.get().uri(MANUAL_REVIEWS + "?limit=101").with(operator(newOperator()))).hasStatus(400);
    }

    @Test
    void ca09_2_forbidsCustomersFromListingOrResolving() {
        UUID id = manualReviewTransfer(newCustomer(), LONG_AGO);

        MvcTestResult list = mvc.get().uri(MANUAL_REVIEWS).with(customer(newCustomer())).exchange();
        MvcTestResult resolution = mvc.post().uri(resolutionUri(id))
                .with(customer(newCustomer()))
                .header(IDEMPOTENCY_KEY, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(resolutionBody("DISCARD", NOTE))
                .exchange();

        assertThat(list).hasStatus(403);
        assertThat(body(list).get("code").asString()).isEqualTo("FORBIDDEN");
        assertThat(resolution).hasStatus(403);
        assertThat(statusOf(id)).isEqualTo("MANUAL_REVIEW");
        assertThat(network.queries(id)).isZero();
    }

    @Test
    void operatorsCannotUseTheCustomerEndpointsAndAnonymousCallersAreUnauthenticated() {
        assertThat(mvc.get().uri(TRANSFERS).with(operator(newOperator()))).hasStatus(403);
        assertThat(mvc.get().uri(MANUAL_REVIEWS)).hasStatus(401);
    }

    @Test
    void ca09_3_confirmsAndCapturesWhenTheNetworkStillDoesNotKnowThePayment() {
        UUID id = manualReviewTransfer(newCustomer(), LONG_AGO);
        String operator = newOperator();
        Instant before = clock.peek();

        MvcTestResult result = resolve(operator, id, "CONFIRM", NOTE, UUID.randomUUID());

        Instant after = clock.peek();
        assertThat(result).hasStatus(202);
        assertThat(result).hasHeader("Location", TRANSFERS + "/" + id);
        JsonNode response = body(result);
        assertThat(response.get("transferId").asString()).isEqualTo(id.toString());
        assertThat(response.get("decision").asString()).isEqualTo("CONFIRM");
        assertThat(response.get("status").asString()).isEqualTo("CAPTURING");
        assertThat(Instant.parse(response.get("resolvedAt").asString())).isBetween(before, after);
        assertThat(network.queries(id)).isEqualTo(1);
        assertThat(commandTypes(id)).containsExactly("ReserveFunds", "CaptureFunds");
        assertThat(hasPaymentInstruction(id)).isFalse();
        Map<String, Object> resolution = resolutionColumns(id);
        assertThat(resolution.get("resolved_by")).isEqualTo(operator);
        assertThat(resolution.get("resolution_decision")).isEqualTo("CONFIRM");
        assertThat(resolution.get("resolution_note")).isEqualTo(NOTE);
        assertThat(resolution.get("resolved_at")).isNotNull();

        sendLedgerEvent(fundsCapturedEvent(UUID.randomUUID(), id));

        awaitStatus(id, "COMPLETED");
    }

    @Test
    void ca09_4_discardsAndReleasesWhenTheNetworkDoesNotAnswer() {
        UUID id = manualReviewTransfer(newCustomer(), LONG_AGO);
        network.onQuery(id, status(503));

        MvcTestResult result = resolve(newOperator(), id, "DISCARD", NOTE, UUID.randomUUID());

        assertThat(result).hasStatus(202);
        assertThat(body(result).get("status").asString()).isEqualTo("RELEASING");
        assertThat(commandTypes(id)).containsExactly("ReserveFunds", "ReleaseFunds");
        assertThat(hasPaymentInstruction(id)).isFalse();

        sendLedgerEvent(fundsReleasedEvent(UUID.randomUUID(), id));

        awaitStatus(id, "REJECTED");
        assertThat(rejectionReasonOf(id)).isEqualTo("DISCARDED_BY_OPERATOR");
    }

    @Test
    void rf09_5_appliesTheDecisionWhenTheNetworkAgreesWithIt() {
        UUID confirmed = manualReviewTransfer(newCustomer(), LONG_AGO);
        UUID discarded = manualReviewTransfer(newCustomer(), LONG_AGO);
        UUID stillProcessing = manualReviewTransfer(newCustomer(), LONG_AGO);
        network.onQuery(confirmed, accepted());
        network.onQuery(discarded, rejected("ACCOUNT_NOT_FOUND"));
        network.onQuery(stillProcessing, processing());

        assertThat(resolve(newOperator(), confirmed, "CONFIRM", NOTE, UUID.randomUUID())).hasStatus(202);
        assertThat(resolve(newOperator(), discarded, "DISCARD", NOTE, UUID.randomUUID())).hasStatus(202);
        assertThat(resolve(newOperator(), stillProcessing, "CONFIRM", NOTE, UUID.randomUUID())).hasStatus(202);

        assertThat(statusOf(confirmed)).isEqualTo("CAPTURING");
        assertThat(statusOf(discarded)).isEqualTo("RELEASING");
        assertThat(rejectionReasonOf(discarded)).isEqualTo("DISCARDED_BY_OPERATOR");
        assertThat(statusOf(stillProcessing)).isEqualTo("CAPTURING");
    }

    @Test
    void ca09_5_refusesADiscardThatTheNetworkContradictsAndChangesNothing() {
        UUID id = manualReviewTransfer(newCustomer(), LONG_AGO);
        network.onQuery(id, accepted());
        String operator = newOperator();

        MvcTestResult result = resolve(operator, id, "DISCARD", NOTE, UUID.randomUUID());

        assertThat(result).hasStatus(409);
        assertThat(body(result).get("code").asString()).isEqualTo("RESOLUTION_CONFLICTS_WITH_NETWORK");
        assertThat(body(result).get("networkStatus").asString()).isEqualTo("ACCEPTED");
        assertThat(statusOf(id)).isEqualTo("MANUAL_REVIEW");
        assertThat(commandTypes(id)).containsExactly("ReserveFunds");
        assertThat(hasPaymentInstruction(id)).isTrue();
        assertThat(resolutionColumns(id).get("resolved_by")).isNull();
        assertThat(auditEvents(id)).singleElement().satisfies(event -> {
            assertThat(event.get("operator_id")).isEqualTo(operator);
            assertThat(event.get("decision")).isEqualTo("DISCARD");
            assertThat(event.get("network_answer")).isEqualTo("ACCEPTED");
            assertThat(event.get("outcome")).isEqualTo("CONFLICTS_WITH_NETWORK");
        });
    }

    @Test
    void rf09_5_refusesAConfirmationOfAPaymentTheNetworkRejected() {
        UUID id = manualReviewTransfer(newCustomer(), LONG_AGO);
        network.onQuery(id, rejected("ACCOUNT_NOT_FOUND"));

        MvcTestResult result = resolve(newOperator(), id, "CONFIRM", NOTE, UUID.randomUUID());

        assertThat(result).hasStatus(409);
        assertThat(body(result).get("networkStatus").asString()).isEqualTo("REJECTED");
        assertThat(statusOf(id)).isEqualTo("MANUAL_REVIEW");
        assertThat(commandTypes(id)).containsExactly("ReserveFunds");
    }

    @Test
    void ca09_6_replaysARepeatedResolutionAndRefusesASecondOne() throws Exception {
        UUID id = manualReviewTransfer(newCustomer(), LONG_AGO);
        String operator = newOperator();
        UUID key = UUID.randomUUID();

        MvcTestResult first = resolve(operator, id, "DISCARD", NOTE, key);
        MvcTestResult replay = resolve(operator, id, "DISCARD", NOTE, key);
        MvcTestResult reused = resolve(operator, id, "DISCARD", NOTE + " Updated.", key);
        MvcTestResult second = resolve(operator, id, "CONFIRM", NOTE, UUID.randomUUID());

        assertThat(first).hasStatus(202);
        assertThat(replay).hasStatus(202);
        assertThat(replay).hasHeader(REPLAYED, "true");
        assertThat(replay.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        assertThat(reused).hasStatus(422);
        assertThat(body(reused).get("code").asString()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(second).hasStatus(409);
        assertThat(body(second).get("code").asString()).isEqualTo("TRANSFER_NOT_IN_MANUAL_REVIEW");
        assertThat(network.queries(id)).isEqualTo(1);
        assertThat(commandTypes(id)).containsExactly("ReserveFunds", "ReleaseFunds");
        assertThat(auditEvents(id)).extracting(event -> event.get("outcome"))
                .containsExactly("APPLIED", "NOT_IN_MANUAL_REVIEW");
    }

    @Test
    void ca09_7_auditsTheResolutionWithoutLoggingTheNoteOrShowingItToTheCustomer(CapturedOutput output)
            throws Exception {
        String customer = newCustomer();
        UUID id = manualReviewTransfer(customer, LONG_AGO);
        String operator = newOperator();
        String note = "Called ACME, reference " + UUID.randomUUID() + ", payment never credited.";

        assertThat(resolve(operator, id, "DISCARD", note, UUID.randomUUID())).hasStatus(202);

        assertThat(auditEvents(id)).singleElement().satisfies(event -> {
            assertThat(event.get("operator_id")).isEqualTo(operator);
            assertThat(event.get("decision")).isEqualTo("DISCARD");
            assertThat(event.get("network_answer")).isEqualTo("NOT_FOUND");
            assertThat(event.get("outcome")).isEqualTo("APPLIED");
            assertThat(event.get("occurred_at")).isNotNull();
        });
        assertThat(output.getOut()).contains("Operator " + operator + " resolved transfer " + id + " with DISCARD");
        assertThat(output.getAll()).doesNotContain(note);
        MvcTestResult seenByCustomer = mvc.get().uri(TRANSFERS + "/" + id).with(customer(customer)).exchange();
        assertThat(seenByCustomer).hasStatus(200);
        String customerView = seenByCustomer.getResponse().getContentAsString();
        assertThat(customerView).doesNotContain(note).doesNotContain(operator);
        assertThat(body(seenByCustomer).get("rejectionReason").asString()).isEqualTo("DISCARDED_BY_OPERATOR");
    }

    @Test
    void rf09_4_requiresAValidDecisionANoteAndAnIdempotencyKey() {
        UUID id = manualReviewTransfer(newCustomer(), LONG_AGO);
        String operator = newOperator();

        MvcTestResult missingDecision = resolveWithBody(operator, id, "{\"note\":\"" + NOTE + "\"}");
        MvcTestResult invalidDecision = resolveWithBody(operator, id, resolutionBody("MAYBE", NOTE));
        MvcTestResult shortNote = resolveWithBody(operator, id, resolutionBody("CONFIRM", "Too short"));
        MvcTestResult longNote = resolveWithBody(operator, id, resolutionBody("CONFIRM", "x".repeat(501)));
        MvcTestResult withoutKey = mvc.post().uri(resolutionUri(id))
                .with(operator(operator))
                .contentType(MediaType.APPLICATION_JSON)
                .content(resolutionBody("CONFIRM", NOTE))
                .exchange();

        assertThat(List.of(missingDecision, invalidDecision, shortNote, longNote)).allSatisfy(result -> {
            assertThat(result).hasStatus(400);
            assertThat(body(result).get("code").asString()).isEqualTo("VALIDATION_FAILED");
        });
        assertThat(body(invalidDecision).get("errors").get(0).get("field").asString()).isEqualTo("decision");
        assertThat(body(shortNote).get("errors").get(0).get("field").asString()).isEqualTo("note");
        assertThat(withoutKey).hasStatus(400);
        assertThat(body(withoutKey).get("code").asString()).isEqualTo("IDEMPOTENCY_KEY_MISSING");
        assertThat(statusOf(id)).isEqualTo("MANUAL_REVIEW");
        assertThat(network.queries(id)).isZero();
        assertThat(auditEvents(id)).isEmpty();
    }

    @Test
    void rf09_8_answersNotFoundOrNotInManualReviewWithoutQueryingTheNetwork() {
        UUID unknown = UUID.randomUUID();
        UUID unconfirmed = reservedInterbankTransfer(processing());
        awaitStatus(unconfirmed, "CONFIRMATION_UNKNOWN");

        MvcTestResult notFound = resolve(newOperator(), unknown, "CONFIRM", NOTE, UUID.randomUUID());
        MvcTestResult notInReview = resolve(newOperator(), unconfirmed, "CONFIRM", NOTE, UUID.randomUUID());

        assertThat(notFound).hasStatus(404);
        assertThat(body(notFound).get("code").asString()).isEqualTo("TRANSFER_NOT_FOUND");
        assertThat(notInReview).hasStatus(409);
        assertThat(body(notInReview).get("code").asString()).isEqualTo("TRANSFER_NOT_IN_MANUAL_REVIEW");
        assertThat(network.queries(unconfirmed)).isZero();
        assertThat(statusOf(unconfirmed)).isEqualTo("CONFIRMATION_UNKNOWN");
        assertThat(auditEvents(unknown)).extracting(event -> event.get("outcome"))
                .containsExactly("TRANSFER_NOT_FOUND");
        assertThat(auditEvents(unconfirmed)).singleElement().satisfies(event -> {
            assertThat(event.get("outcome")).isEqualTo("NOT_IN_MANUAL_REVIEW");
            assertThat(event.get("network_answer")).isNull();
        });
    }

    private UUID manualReviewTransfer(String customer, Instant since) {
        UUID id = createInterbankTransfer(customer, UUID.randomUUID(), "150.00");
        network.onSubmit(id, processing());
        sendLedgerEvent(fundsReservedEvent(UUID.randomUUID(), id));
        awaitStatus(id, "CONFIRMATION_UNKNOWN");
        OffsetDateTime sinceUtc = OffsetDateTime.ofInstant(since, ZoneOffset.UTC);
        jdbc.sql("""
                        UPDATE transfer SET status = 'MANUAL_REVIEW', next_network_attempt_at = NULL,
                            status_changed_at = :since, network_queries = 12, last_network_query_at = :since,
                            last_network_answer = 'PROCESSING'
                        WHERE id = :id
                        """)
                .param("since", sinceUtc)
                .param("id", id)
                .update();
        network.reset();
        return id;
    }

    private List<JsonNode> allManualReviews(String operator, int limit) {
        List<JsonNode> items = new ArrayList<>();
        String cursor = null;
        do {
            MvcTestResult page = mvc.get()
                    .uri(MANUAL_REVIEWS + "?limit=" + limit + (cursor == null ? "" : "&cursor=" + cursor))
                    .with(operator(operator))
                    .exchange();
            assertThat(page).hasStatus(200);
            JsonNode body = body(page);
            body.get("items").forEach(items::add);
            assertThat(body.get("items").size()).isLessThanOrEqualTo(limit);
            cursor = body.has("nextCursor") ? body.get("nextCursor").asString() : null;
        } while (cursor != null);
        return items;
    }

    private MvcTestResult resolve(String operator, UUID transferId, String decision, String note, UUID key) {
        return mvc.post().uri(resolutionUri(transferId))
                .with(operator(operator))
                .header(IDEMPOTENCY_KEY, key.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(resolutionBody(decision, note))
                .exchange();
    }

    private MvcTestResult resolveWithBody(String operator, UUID transferId, String body) {
        return mvc.post().uri(resolutionUri(transferId))
                .with(operator(operator))
                .header(IDEMPOTENCY_KEY, UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private List<Map<String, Object>> auditEvents(UUID transferId) {
        return jdbc.sql("""
                        SELECT operator_id, decision, network_answer, outcome, occurred_at
                        FROM manual_review_audit_event WHERE transfer_id = :id ORDER BY occurred_at, outcome
                        """)
                .param("id", transferId).query().listOfRows();
    }

    private Map<String, Object> resolutionColumns(UUID transferId) {
        return jdbc.sql("""
                        SELECT resolved_by, resolution_decision, resolution_note, resolved_at
                        FROM transfer WHERE id = :id
                        """)
                .param("id", transferId).query().singleRow();
    }

    private String rejectionReasonOf(UUID transferId) {
        return jdbc.sql("SELECT rejection_reason FROM transfer WHERE id = :id").param("id", transferId)
                .query(String.class).single();
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.propertyNames().forEach(names::add);
        return names;
    }

    private static String resolutionUri(UUID transferId) {
        return MANUAL_REVIEWS + "/" + transferId + "/resolution";
    }

    private static String resolutionBody(String decision, String note) {
        return "{\"decision\":\"" + decision + "\",\"note\":\"" + note + "\"}";
    }

    private static String newOperator() {
        return "operator-" + UUID.randomUUID();
    }

    private static RequestPostProcessor operator(String subject) {
        return jwt()
                .jwt(token -> token.subject(subject).claim("realm_access", Map.of("roles", List.of("OPERATOR"))))
                .authorities(new KeycloakRealmRoleConverter());
    }
}
