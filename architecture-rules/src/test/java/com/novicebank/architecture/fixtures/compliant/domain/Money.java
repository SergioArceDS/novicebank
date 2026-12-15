package com.novicebank.architecture.fixtures.compliant.domain;

import java.math.BigDecimal;

public record Money(BigDecimal amount, String currency) {
}
