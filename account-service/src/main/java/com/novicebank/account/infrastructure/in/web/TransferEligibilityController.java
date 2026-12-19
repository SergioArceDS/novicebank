package com.novicebank.account.infrastructure.in.web;

import com.novicebank.account.application.port.in.CheckTransferEligibilityQuery;
import com.novicebank.account.application.port.in.TransferEligibilityRequest;
import com.novicebank.account.domain.account.AccountId;
import com.novicebank.account.domain.account.AccountNumber;
import com.novicebank.account.domain.account.OwnerId;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/{version}/transfer-eligibility-checks")
class TransferEligibilityController {

    private final CheckTransferEligibilityQuery eligibility;

    TransferEligibilityController(CheckTransferEligibilityQuery eligibility) {
        this.eligibility = eligibility;
    }

    @PostMapping
    TransferEligibilityResponse check(@AuthenticationPrincipal(expression = "subject") String subject,
                                      @Valid @RequestBody TransferEligibilityCheckRequest request) {
        return TransferEligibilityResponse.from(eligibility.check(new TransferEligibilityRequest(
                new OwnerId(subject), new AccountId(request.sourceAccountId()),
                destinationNumber(request), request.amount(), request.currency())));
    }

    private static @Nullable AccountNumber destinationNumber(TransferEligibilityCheckRequest request) {
        String number = request.destinationAccountNumber();
        return number == null ? null : new AccountNumber(number);
    }
}
