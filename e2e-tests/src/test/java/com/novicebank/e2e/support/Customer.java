package com.novicebank.e2e.support;

import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class Customer {

    private static final Set<String> ISSUED_ACCOUNT_NUMBERS = ConcurrentHashMap.newKeySet();

    private final ApiSession session;

    Customer(String username, String password, URI issuer, URI api) {
        this.session = new ApiSession(username, password, issuer, api);
    }

    public static Set<String> issuedAccountNumbers() {
        return Set.copyOf(ISSUED_ACCOUNT_NUMBERS);
    }

    public static Set<String> issuedTokens() {
        return ApiSession.issuedTokens();
    }

    public UUID openAccount() {
        HttpResponse<String> response = session.post("/api/v1/accounts", "{\"currency\":\"USD\"}", UUID.randomUUID());
        return UUID.fromString(ApiSession.expect(response, 201).get("id").asString());
    }

    public UUID openAccountWith(String amount) {
        UUID account = openAccount();
        ApiSession.expect(session.post("/api/v1/accounts/" + account + "/demo-deposits",
                "{\"amount\":\"" + amount + "\",\"currency\":\"USD\"}", UUID.randomUUID()), 200);
        return account;
    }

    public JsonNode account(UUID accountId) {
        return ApiSession.expect(session.get("/api/v1/accounts/" + accountId), 200);
    }

    public HttpResponse<String> listAccounts() {
        return session.get("/api/v1/accounts");
    }

    public String balanceOf(UUID accountId) {
        return account(accountId).get("balance").asString();
    }

    public String availableBalanceOf(UUID accountId) {
        return account(accountId).get("availableBalance").asString();
    }

    public String numberOf(UUID accountId) {
        String number = account(accountId).get("number").asString();
        ISSUED_ACCOUNT_NUMBERS.add(number);
        return number;
    }

    public List<JsonNode> entries(UUID accountId) {
        return session.pages("/api/v1/accounts/" + accountId + "/entries?limit=100");
    }

    public HttpResponse<String> transfer(UUID sourceAccountId, String destination, String amount, UUID idempotencyKey) {
        String body = "{\"sourceAccountId\":\"" + sourceAccountId + "\",\"destinationAccountNumber\":\"" + destination
                + "\",\"amount\":\"" + amount + "\",\"currency\":\"USD\"}";
        return session.post("/api/v1/transfers", body, idempotencyKey);
    }

    public HttpResponse<String> interbankTransfer(UUID sourceAccountId, String bankCode, String accountNumber,
                                                  String amount, UUID idempotencyKey) {
        ISSUED_ACCOUNT_NUMBERS.add(accountNumber);
        String body = "{\"type\":\"INTERBANK\",\"sourceAccountId\":\"" + sourceAccountId
                + "\",\"destinationBankCode\":\"" + bankCode + "\",\"destinationAccountNumber\":\"" + accountNumber
                + "\",\"amount\":\"" + amount + "\",\"currency\":\"USD\"}";
        return session.post("/api/v1/transfers", body, idempotencyKey);
    }

    public HttpResponse<String> getTransfer(UUID transferId) {
        return session.get("/api/v1/transfers/" + transferId);
    }

    public HttpResponse<String> getLocation(String location) {
        return session.get(location);
    }

    public List<JsonNode> transfers(String query) {
        return session.pages("/api/v1/transfers?limit=100" + (query.isEmpty() ? "" : "&" + query));
    }

    public static JsonNode json(HttpResponse<String> response) {
        return ApiSession.json(response);
    }
}
