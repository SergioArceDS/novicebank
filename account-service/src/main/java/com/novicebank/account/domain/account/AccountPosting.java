package com.novicebank.account.domain.account;

import com.novicebank.account.domain.money.Money;

public record AccountPosting(long sequence, Money balanceAfter) {
}
