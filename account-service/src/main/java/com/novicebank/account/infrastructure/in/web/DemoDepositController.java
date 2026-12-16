package com.novicebank.account.infrastructure.in.web;

import com.novicebank.account.application.port.in.DemoDepositView;
import com.novicebank.account.application.port.in.IdempotencyKey;
import com.novicebank.account.application.port.in.IdempotentResult;
import com.novicebank.account.application.port.in.MakeDemoDepositCommand;
import com.novicebank.account.application.port.in.MakeDemoDepositUseCase;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.OwnerId;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/{version}/accounts/{accountId}/demo-deposits")
@ConditionalOnBooleanProperty("novicebank.demo.deposits.enabled")
class DemoDepositController {

    private final MakeDemoDepositUseCase demoDeposits;

    DemoDepositController(MakeDemoDepositUseCase demoDeposits) {
        this.demoDeposits = demoDeposits;
    }

    @PostMapping
    ResponseEntity<DemoDepositResponse> deposit(@AuthenticationPrincipal(expression = "subject") String subject,
                                                @RequestHeader(ApiHeaders.IDEMPOTENCY_KEY) UUID idempotencyKey,
                                                @PathVariable UUID accountId,
                                                @Valid @RequestBody DemoDepositRequest request) {
        IdempotentResult<DemoDepositView> result = demoDeposits.deposit(new MakeDemoDepositCommand(
                new IdempotencyKey(idempotencyKey), new OwnerId(subject), new AccountId(accountId),
                request.amount(), request.currency()));
        return ApiHeaders.markReplayed(ResponseEntity.ok(), result.replayed())
                .body(DemoDepositResponse.from(result.value()));
    }
}
