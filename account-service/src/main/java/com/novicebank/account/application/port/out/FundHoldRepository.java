package com.novicebank.account.application.port.out;

import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.hold.FundHold;

import java.util.Optional;
import java.util.UUID;

public interface FundHoldRepository {

    void add(FundHold hold);

    void update(FundHold hold);

    Optional<FundHold> findByTransferId(UUID transferId);

    Optional<FundHold> findByTransferIdForUpdate(UUID transferId);

    Optional<AccountId> findAccountIdByTransferId(UUID transferId);
}
