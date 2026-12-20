package com.novicebank.load.support;

import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

public final class DemoCustomers implements AutoCloseable {

    private static final List<String> USERNAMES = List.of("alice", "bob");
    private static final BigDecimal MIN_AVAILABLE_BALANCE = new BigDecimal("500.00");
    private static final String TOP_UP_AMOUNT = "1000.00";
    private static final String EXTERNAL_BANK = "ACMEBK01";
    private static final String ACCEPTED_EXTERNAL_SUFFIX = "1937";

    private final LoadSettings settings;
    private final TokenSource tokens;
    private final Map<String, List<Account>> accounts;

    private DemoCustomers(LoadSettings settings, TokenSource tokens) {
        this.settings = settings;
        this.tokens = tokens;
        this.accounts = Map.of(USERNAMES.get(0), activeUsdAccounts(USERNAMES.get(0)),
                USERNAMES.get(1), activeUsdAccounts(USERNAMES.get(1)));
    }

    public static DemoCustomers prepare(LoadSettings settings) {
        DemoCustomers customers = new DemoCustomers(settings, TokenSource.start(settings, USERNAMES));
        customers.accounts.values().stream().flatMap(List::stream).forEach(customers::topUpIfLow);
        return customers;
    }

    public TokenSource tokens() {
        return tokens;
    }

    public Iterator<Map<String, Object>> accountReads() {
        AtomicLong turn = new AtomicLong();
        return Stream.generate(() -> {
            String user = USERNAMES.get((int) (turn.getAndIncrement() % USERNAMES.size()));
            return Map.<String, Object>of("user", user, "accountId", any(accounts.get(user)).id());
        }).iterator();
    }

    public Iterator<Map<String, Object>> internalTransfers() {
        AtomicLong turn = new AtomicLong();
        return Stream.generate(() -> {
            int index = (int) (turn.getAndIncrement() % USERNAMES.size());
            String user = USERNAMES.get(index);
            String counterpart = USERNAMES.get((index + 1) % USERNAMES.size());
            return Map.<String, Object>of(
                    "user", user,
                    "sourceAccountId", any(accounts.get(user)).id(),
                    "destinationAccountNumber", any(accounts.get(counterpart)).number());
        }).iterator();
    }

    public Iterator<Map<String, Object>> interbankTransfers() {
        AtomicLong turn = new AtomicLong();
        return Stream.generate(() -> {
            String user = USERNAMES.get((int) (turn.getAndIncrement() % USERNAMES.size()));
            return Map.<String, Object>of(
                    "user", user,
                    "sourceAccountId", any(accounts.get(user)).id(),
                    "destinationBankCode", EXTERNAL_BANK,
                    "destinationAccountNumber", externalAccountNumber());
        }).iterator();
    }

    @Override
    public void close() {
        tokens.close();
    }

    private List<Account> activeUsdAccounts(String username) {
        JsonNode page = SetupHttp.expect(SetupHttp.send(HttpRequest.newBuilder(settings.gateway().resolve("/api/v1/accounts"))
                .header("Authorization", tokens.bearer(username))
                .GET()
                .build()), 200);
        List<Account> active = new ArrayList<>();
        page.get("items").forEach(item -> {
            if ("ACTIVE".equals(item.get("status").asString()) && "USD".equals(item.get("currency").asString())) {
                active.add(new Account(username, UUID.fromString(item.get("id").asString()),
                        item.get("number").asString(), new BigDecimal(item.get("availableBalance").asString())));
            }
        });
        if (active.isEmpty()) {
            throw new IllegalStateException(username + " has no ACTIVE USD account to load-test with");
        }
        return List.copyOf(active);
    }

    private void topUpIfLow(Account account) {
        if (account.availableBalance().compareTo(MIN_AVAILABLE_BALANCE) >= 0) {
            return;
        }
        HttpResponse<String> response = SetupHttp.send(HttpRequest.newBuilder(
                        settings.gateway().resolve("/api/v1/accounts/" + account.id() + "/demo-deposits"))
                .header("Authorization", tokens.bearer(account.owner()))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"amount\":\"" + TOP_UP_AMOUNT + "\",\"currency\":\"USD\"}"))
                .build());
        if (response.statusCode() != 200) {
            System.err.println("Could not top up account " + account.id() + " (status " + response.statusCode()
                    + "); transfers from it may be rejected for insufficient funds");
        }
    }

    private static Account any(List<Account> candidates) {
        return candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
    }

    private static String externalAccountNumber() {
        return "4002" + String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000)) + ACCEPTED_EXTERNAL_SUFFIX;
    }

    private record Account(String owner, UUID id, String number, BigDecimal availableBalance) {
    }
}
