package com.novicebank.account.infrastructure.in.web;

import com.novicebank.account.domain.account.AccountNumber;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

class AccountNumberFormatValidator implements ConstraintValidator<AccountNumberFormat, String> {

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        try {
            new AccountNumber(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
