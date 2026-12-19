package com.novicebank.clearing.service;

@FunctionalInterface
public interface RandomSource {

    double next();
}
