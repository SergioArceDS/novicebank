package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.domain.transfer.TransferId;

public interface ClearingNetwork {

    NetworkAnswer submit(PaymentOrder order);

    NetworkAnswer query(TransferId reference);
}
