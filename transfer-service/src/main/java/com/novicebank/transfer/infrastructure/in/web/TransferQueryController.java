package com.novicebank.transfer.infrastructure.in.web;

import com.novicebank.transfer.application.port.in.GetTransferQuery;
import com.novicebank.transfer.application.port.in.ListTransfersQuery;
import com.novicebank.transfer.application.port.in.TransferHistoryPage;
import com.novicebank.transfer.application.port.in.TransferHistoryRequest;
import com.novicebank.transfer.application.port.in.TransferView;
import com.novicebank.transfer.domain.transfer.CustomerId;
import com.novicebank.transfer.domain.transfer.TransferId;
import com.novicebank.transfer.domain.transfer.TransferStatus;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/{version}/transfers")
class TransferQueryController {

    static final String ADVANCING_RETRY_AFTER_SECONDS = "1";
    static final String UNCONFIRMED_RETRY_AFTER_SECONDS = "10";

    private final GetTransferQuery getTransfer;
    private final ListTransfersQuery listTransfers;
    private final CursorCodec cursors;

    TransferQueryController(GetTransferQuery getTransfer, ListTransfersQuery listTransfers, CursorCodec cursors) {
        this.getTransfer = getTransfer;
        this.listTransfers = listTransfers;
        this.cursors = cursors;
    }

    @GetMapping("/{transferId}")
    ResponseEntity<TransferResponse> transfer(@AuthenticationPrincipal(expression = "subject") String subject,
                                              @PathVariable UUID transferId) {
        TransferView transfer = getTransfer.getTransfer(new CustomerId(subject), new TransferId(transferId));
        ResponseEntity.BodyBuilder response = ResponseEntity.ok();
        String retryAfter = retryAfterSeconds(TransferStatus.valueOf(transfer.status()));
        if (retryAfter != null) {
            response.header(HttpHeaders.RETRY_AFTER, retryAfter);
        }
        return response.body(TransferResponse.from(transfer));
    }

    @GetMapping
    TransferHistoryResponse transfers(@AuthenticationPrincipal(expression = "subject") String subject,
                                      @RequestParam(defaultValue = "20") int limit,
                                      @RequestParam(required = false) @Nullable String cursor,
                                      @RequestParam(required = false) @Nullable TransferStatus status) {
        TransferHistoryPage page = listTransfers.listTransfers(new TransferHistoryRequest(new CustomerId(subject),
                limit, cursor == null ? null : cursors.decodeTransferPosition(cursor), status));
        return new TransferHistoryResponse(
                page.items().stream().map(TransferResponse::from).toList(),
                page.next() == null ? null : cursors.encode(page.next()));
    }

    private static @Nullable String retryAfterSeconds(TransferStatus status) {
        if (status.advancesOnItsOwn()) {
            return ADVANCING_RETRY_AFTER_SECONDS;
        }
        return status == TransferStatus.CONFIRMATION_UNKNOWN ? UNCONFIRMED_RETRY_AFTER_SECONDS : null;
    }
}
