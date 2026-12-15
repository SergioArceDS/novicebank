package com.novicebank.architecture.fixtures.violations.domainleak.domain;

import com.novicebank.architecture.fixtures.violations.domainleak.infrastructure.out.AccountEntity;

public record Account(AccountEntity entity) {
}
