package com.novicebank.transfer.application.port.out;

import com.novicebank.transfer.application.port.in.ManualReviewPosition;
import com.novicebank.transfer.application.port.in.ManualReviewView;
import org.jspecify.annotations.Nullable;

import java.util.List;

public interface ManualReviewReader {

    List<ManualReviewView> findManualReviews(@Nullable ManualReviewPosition after, int limit);
}
