package com.novicebank.transfer.application.port.in;

public interface ListManualReviewsQuery {

    ManualReviewPage listManualReviews(ManualReviewListRequest request);
}
