package com.novicebank.transfer.infrastructure.in.web;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = ConsistentDestinationValidator.class)
@interface ConsistentDestination {

    String message() default "the destination does not match the transfer type";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
