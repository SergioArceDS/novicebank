package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.exception.InvalidRequestException;
import com.novicebank.transfer.application.port.in.GetTransferQuery;
import com.novicebank.transfer.application.port.in.ListTransfersQuery;
import com.novicebank.transfer.application.port.in.TransferHistoryPage;
import com.novicebank.transfer.application.port.in.TransferHistoryRequest;
import com.novicebank.transfer.application.port.in.TransferPosition;
import com.novicebank.transfer.application.port.in.TransferView;
import com.novicebank.transfer.application.port.out.TransferReader;
import com.novicebank.transfer.domain.transfer.CustomerId;
import com.novicebank.transfer.domain.transfer.TransferId;
import com.novicebank.transfer.domain.transfer.TransferNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
class TransferQueryService implements GetTransferQuery, ListTransfersQuery {

    static final int MAX_LIMIT = 100;

    private final TransferReader transfers;

    TransferQueryService(TransferReader transfers) {
        this.transfers = transfers;
    }

    @Override
    public TransferView getTransfer(CustomerId initiator, TransferId id) {
        return transfers.findByIdAndInitiator(id, initiator).orElseThrow(TransferNotFoundException::new);
    }

    @Override
    public TransferHistoryPage listTransfers(TransferHistoryRequest request) {
        if (request.limit() < 1 || request.limit() > MAX_LIMIT) {
            throw new InvalidRequestException("limit", "must be between 1 and " + MAX_LIMIT);
        }
        List<TransferView> rows = transfers.findByInitiator(request.initiator(), request.status(), request.after(),
                request.limit() + 1);
        if (rows.size() <= request.limit()) {
            return new TransferHistoryPage(rows, null);
        }
        List<TransferView> page = rows.subList(0, request.limit());
        return new TransferHistoryPage(page, TransferPosition.of(page.getLast()));
    }
}
