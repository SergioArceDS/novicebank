package com.novicebank.transfer.domain.transfer;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

public sealed interface TransferDestination {

    TransferType type();

    @Nullable BankCode bankCode();

    String maskedAccountNumber();

    record Internal(AccountNumber accountNumber) implements TransferDestination {

        public Internal {
            Objects.requireNonNull(accountNumber, "accountNumber");
        }

        @Override
        public TransferType type() {
            return TransferType.INTERNAL;
        }

        @Override
        public @Nullable BankCode bankCode() {
            return null;
        }

        @Override
        public String maskedAccountNumber() {
            return accountNumber.masked();
        }
    }

    record Interbank(BankCode bankCode, ExternalAccountNumber accountNumber) implements TransferDestination {

        public Interbank {
            Objects.requireNonNull(bankCode, "bankCode");
            Objects.requireNonNull(accountNumber, "accountNumber");
            if (bankCode.isNoviceBank()) {
                throw new IllegalArgumentException("A NoviceBank account is the destination of an internal transfer");
            }
        }

        @Override
        public TransferType type() {
            return TransferType.INTERBANK;
        }

        @Override
        public String maskedAccountNumber() {
            return accountNumber.masked();
        }
    }
}
