package com.novicebank.account.infrastructure.in.web;

import com.novicebank.account.application.port.in.GetStatementQuery;
import com.novicebank.account.application.port.in.StatementPage;
import com.novicebank.account.application.port.in.StatementRequest;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.OwnerId;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/{version}/accounts/{accountId}/entries")
class StatementController {

    private final GetStatementQuery statements;
    private final CursorCodec cursors;

    StatementController(GetStatementQuery statements, CursorCodec cursors) {
        this.statements = statements;
        this.cursors = cursors;
    }

    @GetMapping
    StatementResponse entries(@AuthenticationPrincipal(expression = "subject") String subject,
                              @PathVariable UUID accountId,
                              @RequestParam(defaultValue = "20") int limit,
                              @RequestParam(required = false) @Nullable String cursor,
                              @RequestParam(required = false) @Nullable Instant from,
                              @RequestParam(required = false) @Nullable Instant to) {
        StatementPage page = statements.getStatement(new StatementRequest(new OwnerId(subject),
                new AccountId(accountId), limit, cursor == null ? null : cursors.decode(cursor), from, to));
        return new StatementResponse(
                page.items().stream().map(StatementEntryResponse::from).toList(),
                page.nextBeforeSequence() == null ? null : cursors.encode(page.nextBeforeSequence()));
    }
}
