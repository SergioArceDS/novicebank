package com.novicebank.account.application.port.out;

public interface LedgerEvents {

    void internalTransferPosted(InternalTransferPostedEvent event);

    void fundsReserved(FundsReservedEvent event);

    void fundsCaptured(FundsCapturedEvent event);

    void fundsReleased(FundsReleasedEvent event);

    void ledgerCommandRejected(LedgerCommandRejectedEvent event);
}
