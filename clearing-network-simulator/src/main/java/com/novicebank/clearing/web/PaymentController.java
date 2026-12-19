package com.novicebank.clearing.web;

import com.novicebank.clearing.service.Payment;
import com.novicebank.clearing.service.PaymentService;
import com.novicebank.clearing.service.PaymentStatus;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/payments")
class PaymentController {

    private final PaymentService paymentService;

    PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    ResponseEntity<PaymentResponse> submit(@Valid @RequestBody PaymentRequest request) {
        Payment payment = paymentService.submit(request.toInstruction());
        HttpStatus status = payment.status() == PaymentStatus.PROCESSING ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(status).body(PaymentResponse.from(payment));
    }

    @GetMapping("/{reference}")
    PaymentResponse find(@PathVariable UUID reference) {
        return PaymentResponse.from(paymentService.find(reference));
    }
}
