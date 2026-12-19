package com.novicebank.account.domain.ledger;

import com.novicebank.account.domain.account.AccountNumber;

import java.util.Objects;
import java.util.regex.Pattern;

public sealed interface Counterparty {

    String maskedAccountNumber();

    record Internal(AccountNumber accountNumber) implements Counterparty {

        public Internal {
            Objects.requireNonNull(accountNumber, "accountNumber");
        }

        @Override
        public String maskedAccountNumber() {
            return accountNumber.masked();
        }
    }

    record External(String bankCode, String maskedAccountNumber) implements Counterparty {

        private static final Pattern BANK_CODE = Pattern.compile("[A-Z]{6}[A-Z0-9]{2}");
        private static final Pattern MASKED_NUMBER = Pattern.compile("\\*{2,16}[0-9]{4}");

        public External {
            Objects.requireNonNull(bankCode, "bankCode");
            Objects.requireNonNull(maskedAccountNumber, "maskedAccountNumber");
            if (!BANK_CODE.matcher(bankCode).matches()) {
                throw new IllegalArgumentException("Bank code must be an 8-character BIC");
            }
            if (!MASKED_NUMBER.matcher(maskedAccountNumber).matches()) {
                throw new IllegalArgumentException("External account number must be masked down to its last 4 digits");
            }
        }
    }
}
