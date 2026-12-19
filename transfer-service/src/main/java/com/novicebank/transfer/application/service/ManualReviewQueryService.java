package com.novicebank.transfer.application.service;

import com.novicebank.transfer.application.exception.InvalidRequestException;
import com.novicebank.transfer.application.port.in.ListManualReviewsQuery;
import com.novicebank.transfer.application.port.in.ManualReviewListRequest;
import com.novicebank.transfer.application.port.in.ManualReviewPage;
import com.novicebank.transfer.application.port.in.ManualReviewPosition;
import com.novicebank.transfer.application.port.in.ManualReviewView;
import com.novicebank.transfer.application.port.out.ManualReviewReader;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
class ManualReviewQueryService implements ListManualReviewsQuery {

    static final int MAX_LIMIT = 100;

    private final ManualReviewReader reviews;

    ManualReviewQueryService(ManualReviewReader reviews) {
        this.reviews = reviews;
    }

    @Override
    public ManualReviewPage listManualReviews(ManualReviewListRequest request) {
        if (request.limit() < 1 || request.limit() > MAX_LIMIT) {
            throw new InvalidRequestException("limit", "must be between 1 and " + MAX_LIMIT);
        }
        List<ManualReviewView> rows = reviews.findManualReviews(request.after(), request.limit() + 1);
        if (rows.size() <= request.limit()) {
            return new ManualReviewPage(rows, null);
        }
        List<ManualReviewView> page = rows.subList(0, request.limit());
        return new ManualReviewPage(page, ManualReviewPosition.of(page.getLast()));
    }
}
