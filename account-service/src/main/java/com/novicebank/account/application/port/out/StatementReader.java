package com.novicebank.account.application.port.out;

import com.novicebank.account.application.port.in.StatementEntryView;
import com.novicebank.account.domain.account.AccountId;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;

public interface StatementReader {

    List<StatementEntryView> read(AccountId accountId, @Nullable Long beforeSequence, @Nullable Instant from,
                                  @Nullable Instant to, int limit);
}
