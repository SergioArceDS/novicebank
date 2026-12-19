package com.novicebank.transfer.application.port.in;

public interface ResolveManualReviewUseCase {

    IdempotentResult<ResolutionView> resolve(ResolveManualReviewCommand command);
}
