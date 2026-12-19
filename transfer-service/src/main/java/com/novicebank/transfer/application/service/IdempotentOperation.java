package com.novicebank.transfer.application.service;

enum IdempotentOperation {
    CREATE_TRANSFER,
    RESOLVE_MANUAL_REVIEW
}
