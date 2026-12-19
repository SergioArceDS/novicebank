package com.novicebank.transfer.infrastructure.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface PaymentInstructionJpaRepository extends JpaRepository<PaymentInstructionEntity, UUID> {
}
