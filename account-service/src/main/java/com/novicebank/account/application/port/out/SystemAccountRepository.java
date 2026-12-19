package com.novicebank.account.application.port.out;

import com.novicebank.account.domain.account.AccountId;

import java.util.Currency;

public interface SystemAccountRepository {

    AccountId fundingAccountFor(Currency currency);

    AccountId clearingAccountFor(Currency currency);
}
