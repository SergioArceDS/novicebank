package com.novicebank.transfer.infrastructure.out.http;

import com.novicebank.transfer.application.port.out.PaymentOrder;
import com.novicebank.transfer.domain.transfer.BankCode;

record NetworkPaymentRequest(
        String reference,
        String originBankCode,
        String beneficiaryBankCode,
        String beneficiaryAccountNumber,
        String amount,
        String currency) {

    static NetworkPaymentRequest from(PaymentOrder order) {
        return new NetworkPaymentRequest(
                order.reference().value().toString(),
                BankCode.NOVICEBANK.value(),
                order.beneficiaryBankCode().value(),
                order.beneficiaryAccountNumber().value(),
                order.amount().toPlainString(),
                order.currency().getCurrencyCode());
    }

    @Override
    public String toString() {
        return "NetworkPaymentRequest[reference=" + reference + "]";
    }
}
