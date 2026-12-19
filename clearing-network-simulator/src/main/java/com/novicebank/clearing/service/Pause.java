package com.novicebank.clearing.service;

import java.time.Duration;

@FunctionalInterface
public interface Pause {

    void sleep(Duration duration);
}
