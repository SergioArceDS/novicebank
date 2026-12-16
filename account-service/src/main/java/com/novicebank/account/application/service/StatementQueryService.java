package com.novicebank.account.application.service;

import com.novicebank.account.application.exception.InvalidRequestException;
import com.novicebank.account.application.port.in.GetStatementQuery;
import com.novicebank.account.application.port.in.StatementEntryView;
import com.novicebank.account.application.port.in.StatementPage;
import com.novicebank.account.application.port.in.StatementRequest;
import com.novicebank.account.application.port.out.AccountRepository;
import com.novicebank.account.application.port.out.StatementReader;
import com.novicebank.account.domain.account.AccountNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
class StatementQueryService implements GetStatementQuery {

    static final int MAX_LIMIT = 100;

    private final AccountRepository accounts;
    private final StatementReader statements;

    StatementQueryService(AccountRepository accounts, StatementReader statements) {
        this.accounts = accounts;
        this.statements = statements;
    }

    @Override
    public StatementPage getStatement(StatementRequest request) {
        if (request.limit() < 1 || request.limit() > MAX_LIMIT) {
            throw new InvalidRequestException("limit", "must be between 1 and " + MAX_LIMIT);
        }
        if (request.from() != null && request.to() != null && request.from().isAfter(request.to())) {
            throw new InvalidRequestException("from", "must not be after to");
        }
        accounts.findByIdAndOwner(request.accountId(), request.owner())
                .orElseThrow(AccountNotFoundException::new);

        List<StatementEntryView> rows = statements.read(request.accountId(), request.beforeSequence(),
                request.from(), request.to(), request.limit() + 1);
        if (rows.size() <= request.limit()) {
            return new StatementPage(rows, null);
        }
        List<StatementEntryView> page = rows.subList(0, request.limit());
        return new StatementPage(page, page.getLast().sequence());
    }
}
