package com.novicebank.load.support;

import io.gatling.javaapi.core.ChainBuilder;
import io.gatling.javaapi.core.Session;
import io.gatling.javaapi.core.Slo;
import io.gatling.javaapi.http.HttpProtocolBuilder;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import static io.gatling.javaapi.core.CoreDsl.StringBody;
import static io.gatling.javaapi.core.CoreDsl.asLongAsDuring;
import static io.gatling.javaapi.core.CoreDsl.exec;
import static io.gatling.javaapi.core.CoreDsl.group;
import static io.gatling.javaapi.core.CoreDsl.jsonPath;
import static io.gatling.javaapi.core.CoreDsl.pause;
import static io.gatling.javaapi.core.CoreDsl.slo;
import static io.gatling.javaapi.http.HttpDsl.http;
import static io.gatling.javaapi.http.HttpDsl.status;

public final class GatewayRequests {

    public static final String CREATE_TRANSFER = "Create transfer";
    public static final String SETTLE_TRANSFER = "Settle transfer";

    private static final Duration POLL_INTERVAL = Duration.ofMillis(200);
    private static final String INTERNAL_TRANSFER_BODY = """
            {"sourceAccountId":"#{sourceAccountId}","destinationAccountNumber":"#{destinationAccountNumber}",\
            "amount":"0.01","currency":"USD"}""";
    private static final String INTERBANK_TRANSFER_BODY = """
            {"type":"INTERBANK","sourceAccountId":"#{sourceAccountId}","destinationBankCode":"#{destinationBankCode}",\
            "destinationAccountNumber":"#{destinationAccountNumber}","amount":"0.01","currency":"USD"}""";

    private GatewayRequests() {
    }

    public static HttpProtocolBuilder protocol(LoadSettings settings) {
        return http.baseUrl(settings.gateway().toString())
                .acceptHeader("application/json")
                .contentTypeHeader("application/json")
                .userAgentHeader("novicebank-load-tests")
                .shareConnections();
    }

    public static ChainBuilder readAccount(TokenSource tokens) {
        return exec(
                http("List accounts").get("/api/v1/accounts")
                        .header("Authorization", bearer(tokens))
                        .check(status().is(200)),
                http("Get account").get("/api/v1/accounts/#{accountId}")
                        .header("Authorization", bearer(tokens))
                        .check(status().is(200)),
                http("List entries").get("/api/v1/accounts/#{accountId}/entries?limit=20")
                        .header("Authorization", bearer(tokens))
                        .check(status().is(200)));
    }

    public static ChainBuilder createInternalTransfer(TokenSource tokens) {
        return createTransfer(tokens, INTERNAL_TRANSFER_BODY);
    }

    public static ChainBuilder createInterbankTransfer(TokenSource tokens) {
        return createTransfer(tokens, INTERBANK_TRANSFER_BODY);
    }

    public static ChainBuilder settle(TokenSource tokens, List<String> settledStatuses, Duration timeout,
                                      List<String> expectedStatuses) {
        return group(SETTLE_TRANSFER).on(
                asLongAsDuring(session -> !settledStatuses.contains(session.getString("status")), timeout).on(
                        pause(POLL_INTERVAL),
                        exec(http("Poll transfer").get("/api/v1/transfers/#{transferId}")
                                .header("Authorization", bearer(tokens))
                                .check(status().is(200), jsonPath("$.status").saveAs("status")))),
                exec(http("Final transfer status").get("/api/v1/transfers/#{transferId}")
                        .header("Authorization", bearer(tokens))
                        .check(status().is(200), jsonPath("$.status").in(expectedStatuses))));
    }

    public static List<Slo> transferSlos(LoadSettings settings) {
        return List.of(
                slo.request(CREATE_TRANSFER).responseTime().percentile(95).lt(settings.p95Millis()),
                slo.group(SETTLE_TRANSFER).errorRatio().lt(settings.maxFailedPercent()),
                slo.requests().errorRatio().lt(settings.maxFailedPercent()));
    }

    private static ChainBuilder createTransfer(TokenSource tokens, String body) {
        return exec(http(CREATE_TRANSFER).post("/api/v1/transfers")
                .header("Authorization", bearer(tokens))
                .header("Idempotency-Key", session -> UUID.randomUUID().toString())
                .body(StringBody(body))
                .check(status().is(202), jsonPath("$.id").saveAs("transferId"), jsonPath("$.status").saveAs("status")))
                .exitHereIfFailed();
    }

    private static Function<Session, String> bearer(TokenSource tokens) {
        return session -> tokens.bearer(session.getString("user"));
    }
}
