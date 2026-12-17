package com.novicebank.account.application.port.out;

public interface LedgerEvents {

    void internalTransferPosted(InternalTransferPostedEvent event);

    void ledgerCommandRejected(LedgerCommandRejectedEvent event);
}
