package com.novicebank.account.application.service;

import com.novicebank.account.domain.account.Account;
import com.novicebank.account.domain.hold.FundHold;

record LockedHold(FundHold hold, Account account) {
}
