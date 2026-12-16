package com.novicebank.account.application.service;

import com.novicebank.account.application.port.in.AccountView;
import com.novicebank.account.application.port.in.GetAccountsQuery;
import com.novicebank.account.application.port.out.AccountRepository;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNotFoundException;
import com.novicebank.account.domain.account.OwnerId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
class AccountQueryService implements GetAccountsQuery {

    private final AccountRepository accounts;

    AccountQueryService(AccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    public List<AccountView> listAccounts(OwnerId owner) {
        return accounts.findByOwner(owner).stream().map(AccountView::from).toList();
    }

    @Override
    public AccountView getAccount(OwnerId owner, AccountId accountId) {
        return accounts.findByIdAndOwner(accountId, owner)
                .map(AccountView::from)
                .orElseThrow(AccountNotFoundException::new);
    }
}
