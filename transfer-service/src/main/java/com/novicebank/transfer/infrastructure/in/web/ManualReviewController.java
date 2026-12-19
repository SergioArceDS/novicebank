package com.novicebank.transfer.infrastructure.in.web;

import com.novicebank.transfer.application.port.in.IdempotencyKey;
import com.novicebank.transfer.application.port.in.IdempotentResult;
import com.novicebank.transfer.application.port.in.ListManualReviewsQuery;
import com.novicebank.transfer.application.port.in.ManualReviewListRequest;
import com.novicebank.transfer.application.port.in.ManualReviewPage;
import com.novicebank.transfer.application.port.in.ResolutionView;
import com.novicebank.transfer.application.port.in.ResolveManualReviewCommand;
import com.novicebank.transfer.application.port.in.ResolveManualReviewUseCase;
import com.novicebank.transfer.domain.transfer.OperatorId;
import com.novicebank.transfer.domain.transfer.TransferId;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/{version}/manual-reviews")
class ManualReviewController {

    private final ListManualReviewsQuery listManualReviews;
    private final ResolveManualReviewUseCase resolveManualReview;
    private final CursorCodec cursors;

    ManualReviewController(ListManualReviewsQuery listManualReviews, ResolveManualReviewUseCase resolveManualReview,
                           CursorCodec cursors) {
        this.listManualReviews = listManualReviews;
        this.resolveManualReview = resolveManualReview;
        this.cursors = cursors;
    }

    @GetMapping
    ManualReviewListResponse manualReviews(@RequestParam(defaultValue = "20") int limit,
                                           @RequestParam(required = false) @Nullable String cursor) {
        ManualReviewPage page = listManualReviews.listManualReviews(new ManualReviewListRequest(limit,
                cursor == null ? null : cursors.decodeManualReviewPosition(cursor)));
        return new ManualReviewListResponse(
                page.items().stream().map(ManualReviewResponse::from).toList(),
                page.next() == null ? null : cursors.encode(page.next()));
    }

    @PostMapping("/{transferId}/resolution")
    ResponseEntity<ResolutionResponse> resolve(@AuthenticationPrincipal(expression = "subject") String subject,
                                               @PathVariable UUID transferId,
                                               @RequestHeader(ApiHeaders.IDEMPOTENCY_KEY) UUID idempotencyKey,
                                               @Valid @RequestBody ResolveManualReviewRequest request) {
        IdempotentResult<ResolutionView> result = resolveManualReview.resolve(new ResolveManualReviewCommand(
                new IdempotencyKey(idempotencyKey), new OperatorId(subject), new TransferId(transferId),
                request.resolutionDecision(), request.note()));
        return ApiHeaders.markReplayed(
                        ResponseEntity.accepted().location(URI.create(TransferController.LOCATION_PREFIX + transferId)),
                        result.replayed())
                .body(ResolutionResponse.from(result.value()));
    }
}
