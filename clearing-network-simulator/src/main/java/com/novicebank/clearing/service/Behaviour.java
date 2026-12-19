package com.novicebank.clearing.service;

enum Behaviour {
    REJECT_ACCOUNT_NOT_FOUND("9001"),
    LOSE_RESPONSE("9002"),
    DROP_FIRST_DELIVERY("9003"),
    STAY_PROCESSING("9004"),
    UNAVAILABLE("9005"),
    ACCEPT("");

    private final String accountSuffix;

    Behaviour(String accountSuffix) {
        this.accountSuffix = accountSuffix;
    }

    static Behaviour forAccount(String accountNumber) {
        for (Behaviour behaviour : values()) {
            if (!behaviour.accountSuffix.isEmpty() && accountNumber.endsWith(behaviour.accountSuffix)) {
                return behaviour;
            }
        }
        return ACCEPT;
    }
}
