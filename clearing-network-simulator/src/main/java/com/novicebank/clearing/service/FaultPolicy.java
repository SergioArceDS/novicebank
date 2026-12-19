package com.novicebank.clearing.service;

import java.time.Duration;
import java.util.Set;

public record FaultPolicy(Set<String> participantBanks, Duration lostResponseDelay, double unavailableRate,
                          double lostResponseRate, double delayRate, Duration maxDelay) {

    public FaultPolicy {
        participantBanks = Set.copyOf(participantBanks);
    }

    boolean isParticipant(String bankCode) {
        return participantBanks.contains(bankCode);
    }

    Fault randomFault(RandomSource random) {
        double roll = random.next();
        if (roll < unavailableRate) {
            return new Fault.Unavailable();
        }
        if (roll < unavailableRate + lostResponseRate) {
            return new Fault.LostResponse();
        }
        if (roll < unavailableRate + lostResponseRate + delayRate) {
            return new Fault.Delay(Duration.ofMillis((long) (maxDelay.toMillis() * random.next())));
        }
        return new Fault.None();
    }
}
