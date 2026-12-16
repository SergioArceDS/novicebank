package com.novicebank.account.application.port.in;

import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.OwnerId;

import java.util.List;

public interface GetAccountsQuery {

    List<AccountView> listAccounts(OwnerId owner);

    AccountView getAccount(OwnerId owner, AccountId accountId);
}
