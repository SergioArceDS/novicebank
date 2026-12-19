package com.novicebank.transfer.infrastructure.in.web;

import com.novicebank.transfer.domain.transfer.AccountNumber;
import com.novicebank.transfer.domain.transfer.BankCode;
import com.novicebank.transfer.domain.transfer.ExternalAccountNumber;
import com.novicebank.transfer.domain.transfer.TransferType;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.function.Consumer;

class ConsistentDestinationValidator implements ConstraintValidator<ConsistentDestination, CreateTransferRequest> {

    private static final String BANK_CODE = "destinationBankCode";
    private static final String ACCOUNT_NUMBER = "destinationAccountNumber";

    @Override
    public boolean isValid(@Nullable CreateTransferRequest request, ConstraintValidatorContext context) {
        if (request == null || !isKnownType(request.type())) {
            return true;
        }
        context.disableDefaultConstraintViolation();
        return switch (request.transferType()) {
            case INTERNAL -> validInternal(request, context);
            case INTERBANK -> validInterbank(request, context);
        };
    }

    private static boolean validInternal(CreateTransferRequest request, ConstraintValidatorContext context) {
        boolean valid = true;
        if (request.destinationBankCode() != null) {
            valid = violation(context, BANK_CODE, "must be absent in an INTERNAL transfer");
        }
        if (!accepts(request.destinationAccountNumber(), AccountNumber::new)) {
            valid = violation(context, ACCOUNT_NUMBER, "must have 12 digits and a valid check digit");
        }
        return valid;
    }

    private static boolean validInterbank(CreateTransferRequest request, ConstraintValidatorContext context) {
        boolean valid = true;
        String bankCode = request.destinationBankCode();
        if (bankCode == null) {
            valid = violation(context, BANK_CODE, "must not be null in an INTERBANK transfer");
        } else if (!accepts(bankCode, BankCode::new)) {
            valid = violation(context, BANK_CODE, "must be an 8-character BIC");
        } else if (new BankCode(bankCode).isNoviceBank()) {
            valid = violation(context, BANK_CODE, "must be another bank; use an INTERNAL transfer for NoviceBank");
        }
        if (!accepts(request.destinationAccountNumber(), ExternalAccountNumber::new)) {
            valid = violation(context, ACCOUNT_NUMBER, "must have between 6 and 20 digits");
        }
        return valid;
    }

    private static boolean isKnownType(@Nullable String type) {
        return type == null || Arrays.stream(TransferType.values()).anyMatch(known -> known.name().equals(type));
    }

    private static boolean accepts(@Nullable String value, Consumer<String> constructor) {
        if (value == null) {
            return true;
        }
        try {
            constructor.accept(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean violation(ConstraintValidatorContext context, String field, String message) {
        context.buildConstraintViolationWithTemplate(message).addPropertyNode(field).addConstraintViolation();
        return false;
    }
}
