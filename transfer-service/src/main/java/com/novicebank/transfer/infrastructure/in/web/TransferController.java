package com.novicebank.transfer.infrastructure.in.web;

import com.novicebank.transfer.application.port.in.CreateTransferCommand;
import com.novicebank.transfer.application.port.in.CreateTransferUseCase;
import com.novicebank.transfer.application.port.in.IdempotencyKey;
import com.novicebank.transfer.application.port.in.IdempotentResult;
import com.novicebank.transfer.application.port.in.TransferView;
import com.novicebank.transfer.domain.transfer.AccountNumber;
import com.novicebank.transfer.domain.transfer.CustomerId;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/{version}/transfers")
class TransferController {

    static final String LOCATION_PREFIX = "/api/v1/transfers/";

    private final CreateTransferUseCase createTransfer;

    TransferController(CreateTransferUseCase createTransfer) {
        this.createTransfer = createTransfer;
    }

    @PostMapping
    ResponseEntity<TransferResponse> create(@AuthenticationPrincipal(expression = "subject") String subject,
                                            @RequestHeader(ApiHeaders.IDEMPOTENCY_KEY) UUID idempotencyKey,
                                            @Valid @RequestBody CreateTransferRequest request) {
        IdempotentResult<TransferView> result = createTransfer.create(new CreateTransferCommand(
                new IdempotencyKey(idempotencyKey), new CustomerId(subject), request.sourceAccountId(),
                new AccountNumber(request.destinationAccountNumber()), request.amount(), request.currency(),
                request.description()));
        TransferView transfer = result.value();
        return ApiHeaders.markReplayed(
                        ResponseEntity.accepted().location(URI.create(LOCATION_PREFIX + transfer.id())),
                        result.replayed())
                .body(TransferResponse.from(transfer));
    }
}
