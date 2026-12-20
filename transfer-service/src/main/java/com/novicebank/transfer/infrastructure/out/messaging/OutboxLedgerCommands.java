package com.novicebank.transfer.infrastructure.out.messaging;

import com.novicebank.transfer.application.port.out.FundsCaptureRequest;
import com.novicebank.transfer.application.port.out.FundsReservationRequest;
import com.novicebank.transfer.application.port.out.InternalTransferPostingRequest;
import com.novicebank.transfer.application.port.out.LedgerCommands;
import com.novicebank.transfer.infrastructure.config.MessagingProperties;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Component
class OutboxLedgerCommands implements LedgerCommands {

    static final String POST_INTERNAL_TRANSFER = "PostInternalTransfer";
    static final String RESERVE_FUNDS = "ReserveFunds";
    static final String CAPTURE_FUNDS = "CaptureFunds";
    static final String RELEASE_FUNDS = "ReleaseFunds";

    private final OutboxWriter outbox;
    private final MessagingProperties properties;

    OutboxLedgerCommands(OutboxWriter outbox, MessagingProperties properties) {
        this.outbox = outbox;
        this.properties = properties;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void postInternalTransfer(InternalTransferPostingRequest request) {
        enqueue(POST_INTERNAL_TRANSFER, request.transferId(), new PostInternalTransferPayload(
                request.transferId().toString(),
                request.initiatorId(),
                request.sourceAccountId().toString(),
                request.destinationAccountNumber().value(),
                request.amount(),
                request.currency(),
                request.description()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserveFunds(FundsReservationRequest request) {
        enqueue(RESERVE_FUNDS, request.transferId(), new ReserveFundsPayload(
                request.transferId().toString(),
                request.initiatorId(),
                request.sourceAccountId().toString(),
                request.amount(),
                request.currency()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void captureFunds(FundsCaptureRequest request) {
        enqueue(CAPTURE_FUNDS, request.transferId(), new CaptureFundsPayload(
                request.transferId().toString(),
                request.description(),
                request.counterpartyBankCode(),
                request.counterpartyAccountNumberMasked()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseFunds(UUID transferId) {
        enqueue(RELEASE_FUNDS, transferId, new ReleaseFundsPayload(transferId.toString()));
    }

    private void enqueue(String type, UUID transferId, Object payload) {
        outbox.enqueue(properties.ledgerCommandsTopic(), type, transferId, payload);
    }
}
