package com.novicebank.account.application.port.in;

public interface GetStatementQuery {

    StatementPage getStatement(StatementRequest request);
}
