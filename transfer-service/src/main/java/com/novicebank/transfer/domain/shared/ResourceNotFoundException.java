package com.novicebank.transfer.domain.shared;

public abstract class ResourceNotFoundException extends DomainException {

    protected ResourceNotFoundException(String code, String message) {
        super(code, message);
    }
}
