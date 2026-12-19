package com.novicebank.clearing.service;

import java.time.Duration;

sealed interface Fault {

    record None() implements Fault {
    }

    record Unavailable() implements Fault {
    }

    record LostResponse() implements Fault {
    }

    record Delay(Duration duration) implements Fault {
    }
}
