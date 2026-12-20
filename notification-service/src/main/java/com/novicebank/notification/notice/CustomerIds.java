package com.novicebank.notification.notice;

final class CustomerIds {

    static final int MAX_LENGTH = 255;

    private CustomerIds() {
    }

    static String require(String customerId, String field) {
        if (customerId == null || customerId.isBlank() || customerId.length() > MAX_LENGTH) {
            throw new IllegalArgumentException(field + " must be a customer id of 1 to 255 characters");
        }
        return customerId;
    }
}
