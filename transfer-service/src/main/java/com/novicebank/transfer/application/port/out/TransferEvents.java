package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.domain.transfer.CreditedAccount;
import com.novicebank.transfer.domain.transfer.Transfer;
import org.jspecify.annotations.Nullable;

public interface TransferEvents {

    void completed(Transfer transfer, @Nullable CreditedAccount creditedAccount);

    void rejected(Transfer transfer);

    void underReview(Transfer transfer);
}
