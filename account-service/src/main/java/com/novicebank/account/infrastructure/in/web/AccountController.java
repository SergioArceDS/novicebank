package com.novicebank.account.infrastructure.in.web;

import com.novicebank.account.application.port.in.AccountView;
import com.novicebank.account.application.port.in.GetAccountsQuery;
import com.novicebank.account.application.port.in.IdempotencyKey;
import com.novicebank.account.application.port.in.IdempotentResult;
import com.novicebank.account.application.port.in.OpenAccountCommand;
import com.novicebank.account.application.port.in.OpenAccountUseCase;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.OwnerId;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/{version}/accounts")
class AccountController {

    static final String ACCOUNTS_PATH = "/api/v1/accounts/";

    private final OpenAccountUseCase openAccount;
    private final GetAccountsQuery accounts;

    AccountController(OpenAccountUseCase openAccount, GetAccountsQuery accounts) {
        this.openAccount = openAccount;
        this.accounts = accounts;
    }

    @PostMapping
    ResponseEntity<AccountResponse> open(@AuthenticationPrincipal(expression = "subject") String subject,
                                         @RequestHeader(ApiHeaders.IDEMPOTENCY_KEY) UUID idempotencyKey,
                                         @Valid @RequestBody OpenAccountRequest request) {
        IdempotentResult<AccountView> result = openAccount.open(
                new OpenAccountCommand(new IdempotencyKey(idempotencyKey), new OwnerId(subject), request.currency()));
        return ApiHeaders.markReplayed(ResponseEntity.status(HttpStatus.CREATED), result.replayed())
                .location(URI.create(ACCOUNTS_PATH + result.value().id()))
                .body(AccountResponse.from(result.value()));
    }

    @GetMapping
    AccountListResponse list(@AuthenticationPrincipal(expression = "subject") String subject) {
        return new AccountListResponse(accounts.listAccounts(new OwnerId(subject)).stream()
                .map(AccountResponse::from)
                .toList());
    }

    @GetMapping("/{accountId}")
    AccountResponse get(@AuthenticationPrincipal(expression = "subject") String subject,
                        @PathVariable UUID accountId) {
        return AccountResponse.from(accounts.getAccount(new OwnerId(subject), new AccountId(accountId)));
    }
}
