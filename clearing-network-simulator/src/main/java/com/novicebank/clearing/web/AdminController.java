package com.novicebank.clearing.web;

import com.novicebank.clearing.service.NetworkAvailabilityService;
import com.novicebank.clearing.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/admin")
class AdminController {

    private final NetworkAvailabilityService availability;
    private final PaymentService paymentService;

    AdminController(NetworkAvailabilityService availability, PaymentService paymentService) {
        this.availability = availability;
        this.paymentService = paymentService;
    }

    @GetMapping("/outage")
    OutageResponse outage() {
        return new OutageResponse(availability.isOutageActive());
    }

    @PutMapping("/outage")
    OutageResponse changeOutage(@Valid @RequestBody OutageRequest request) {
        return new OutageResponse(availability.setOutage(request.active()));
    }

    @GetMapping("/payments/{reference}")
    PaymentInspectionResponse inspect(@PathVariable UUID reference) {
        return PaymentInspectionResponse.from(paymentService.inspect(reference));
    }

    @PutMapping("/payments/{reference}/settlement")
    PaymentResponse settle(@PathVariable UUID reference, @Valid @RequestBody SettlementRequest request) {
        return PaymentResponse.from(paymentService.settle(reference, request.status(), request.reason()));
    }
}
