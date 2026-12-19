package com.novicebank.clearing.repository;

import com.novicebank.clearing.service.Payment;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Repository
public class PaymentRepository {

    private final Map<UUID, Payment> payments = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger> deliveries = new ConcurrentHashMap<>();

    public Optional<Payment> findByReference(UUID reference) {
        return Optional.ofNullable(payments.get(reference));
    }

    public Payment saveIfAbsent(Payment payment) {
        Payment existing = payments.putIfAbsent(payment.reference(), payment);
        return existing == null ? payment : existing;
    }

    public boolean replace(Payment current, Payment updated) {
        return payments.replace(current.reference(), current, updated);
    }

    public int recordDelivery(UUID reference) {
        return deliveries.computeIfAbsent(reference, ignored -> new AtomicInteger()).incrementAndGet();
    }

    public int deliveriesOf(UUID reference) {
        AtomicInteger count = deliveries.get(reference);
        return count == null ? 0 : count.get();
    }
}
