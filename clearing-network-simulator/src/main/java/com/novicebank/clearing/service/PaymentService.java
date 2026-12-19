package com.novicebank.clearing.service;

import com.novicebank.clearing.repository.PaymentRepository;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository repository;
    private final NetworkAvailabilityService availability;
    private final FaultPolicy policy;
    private final RandomSource random;
    private final Pause pause;
    private final Clock clock;

    PaymentService(PaymentRepository repository, NetworkAvailabilityService availability, FaultPolicy policy,
                   RandomSource random, Pause pause, Clock clock) {
        this.repository = repository;
        this.availability = availability;
        this.policy = policy;
        this.random = random;
        this.pause = pause;
        this.clock = clock;
    }

    public Payment submit(PaymentInstruction instruction) {
        availability.requireAvailable();
        int delivery = repository.recordDelivery(instruction.reference());
        Behaviour behaviour = Behaviour.forAccount(instruction.beneficiaryAccountNumber());
        Optional<Payment> existing = repository.findByReference(instruction.reference());
        if (existing.isPresent()) {
            return replay(existing.get(), instruction, behaviour);
        }
        return process(instruction, behaviour, delivery);
    }

    public Payment find(UUID reference) {
        availability.requireAvailable();
        return repository.findByReference(reference).orElseThrow(PaymentNotFoundException::new);
    }

    public PaymentInspection inspect(UUID reference) {
        int deliveries = repository.deliveriesOf(reference);
        Payment payment = repository.findByReference(reference).orElse(null);
        if (deliveries == 0 && payment == null) {
            throw new PaymentNotFoundException();
        }
        return new PaymentInspection(reference, deliveries, payment);
    }

    public Payment settle(UUID reference, PaymentStatus outcome, @Nullable RejectionReason reason) {
        requireValidSettlement(outcome, reason);
        Payment current = repository.findByReference(reference).orElseThrow(PaymentNotFoundException::new);
        if (current.isSettled()) {
            throw new PaymentAlreadySettledException();
        }
        Payment settled = outcome == PaymentStatus.ACCEPTED
                ? Payment.accepted(current.instruction(), clock.instant())
                : Payment.rejected(current.instruction(), reason, clock.instant());
        if (!repository.replace(current, settled)) {
            throw new PaymentAlreadySettledException();
        }
        log.info("Payment {} settled by an administrator as {}", reference, outcome);
        return settled;
    }

    private Payment replay(Payment existing, PaymentInstruction instruction, Behaviour behaviour) {
        requireSameInstruction(existing, instruction);
        log.info("Payment {} delivered again, returning its stored result {}", existing.reference(),
                existing.status());
        if (behaviour == Behaviour.LOSE_RESPONSE) {
            pause.sleep(policy.lostResponseDelay());
        }
        return existing;
    }

    private Payment process(PaymentInstruction instruction, Behaviour behaviour, int delivery) {
        if (!policy.isParticipant(instruction.originBankCode())
                || !policy.isParticipant(instruction.beneficiaryBankCode())) {
            return store(Payment.rejected(instruction, RejectionReason.UNKNOWN_BANK, clock.instant()));
        }
        return switch (behaviour) {
            case REJECT_ACCOUNT_NOT_FOUND ->
                    store(Payment.rejected(instruction, RejectionReason.ACCOUNT_NOT_FOUND, clock.instant()));
            case LOSE_RESPONSE -> loseResponse(store(Payment.accepted(instruction, clock.instant())));
            case DROP_FIRST_DELIVERY -> delivery == 1
                    ? drop(instruction)
                    : store(Payment.accepted(instruction, clock.instant()));
            case STAY_PROCESSING -> store(Payment.processing(instruction));
            case UNAVAILABLE -> unavailable(instruction);
            case ACCEPT -> acceptWithRandomFaults(instruction);
        };
    }

    private Payment acceptWithRandomFaults(PaymentInstruction instruction) {
        return switch (policy.randomFault(random)) {
            case Fault.None ignored -> store(Payment.accepted(instruction, clock.instant()));
            case Fault.Unavailable ignored -> unavailable(instruction);
            case Fault.LostResponse ignored -> loseResponse(store(Payment.accepted(instruction, clock.instant())));
            case Fault.Delay(var duration) -> {
                pause.sleep(duration);
                yield store(Payment.accepted(instruction, clock.instant()));
            }
        };
    }

    private Payment store(Payment candidate) {
        Payment stored = repository.saveIfAbsent(candidate);
        if (stored != candidate) {
            requireSameInstruction(stored, candidate.instruction());
        }
        log.info("Payment {} to account {} at {} processed as {}{}", stored.reference(),
                stored.instruction().maskedAccountNumber(), stored.instruction().beneficiaryBankCode(),
                stored.status(), stored.reason() == null ? "" : " (" + stored.reason() + ")");
        return stored;
    }

    private Payment loseResponse(Payment payment) {
        log.info("Payment {} will answer after the client gives up", payment.reference());
        pause.sleep(policy.lostResponseDelay());
        return payment;
    }

    private Payment drop(PaymentInstruction instruction) {
        log.info("Payment {} dropped without processing", instruction.reference());
        pause.sleep(policy.lostResponseDelay());
        throw new ResponseLostException();
    }

    private Payment unavailable(PaymentInstruction instruction) {
        log.info("Payment {} refused because the network is unavailable", instruction.reference());
        throw new NetworkUnavailableException();
    }

    private static void requireSameInstruction(Payment existing, PaymentInstruction instruction) {
        if (!existing.instruction().equals(instruction)) {
            log.warn("Payment {} delivered again with different content", instruction.reference());
            throw new ReferenceConflictException();
        }
    }

    private static void requireValidSettlement(PaymentStatus outcome, @Nullable RejectionReason reason) {
        if (outcome == PaymentStatus.PROCESSING) {
            throw new InvalidSettlementException("status", "must be ACCEPTED or REJECTED");
        }
        if (outcome == PaymentStatus.REJECTED && reason == null) {
            throw new InvalidSettlementException("reason", "is required when the status is REJECTED");
        }
        if (outcome == PaymentStatus.ACCEPTED && reason != null) {
            throw new InvalidSettlementException("reason", "is only allowed when the status is REJECTED");
        }
    }
}
