package com.novicebank.gateway.error;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.net.SocketTimeoutException;

@RestControllerAdvice
class GatewayExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayExceptionHandler.class);
    private static final String SERVICE_UNAVAILABLE = "SERVICE_UNAVAILABLE";
    private static final String UNAVAILABLE_DETAIL = "The service is temporarily unavailable. Try again later.";

    private final CurrentTrace currentTrace;

    GatewayExceptionHandler(CurrentTrace currentTrace) {
        this.currentTrace = currentTrace;
    }

    @ExceptionHandler(ResourceAccessException.class)
    ResponseEntity<ProblemDetail> handleUnreachable(ResourceAccessException exception, HttpServletRequest request) {
        if (causedByTimeout(exception)) {
            log.warn("Upstream service did not respond in time for {} {}", request.getMethod(),
                    request.getRequestURI());
            return respond(request, HttpStatus.GATEWAY_TIMEOUT, "GATEWAY_TIMEOUT",
                    "The service did not respond in time. Check the result before repeating the request.");
        }
        log.warn("Upstream service could not be reached for {} {}", request.getMethod(), request.getRequestURI());
        return respond(request, HttpStatus.SERVICE_UNAVAILABLE, SERVICE_UNAVAILABLE, UNAVAILABLE_DETAIL);
    }

    @ExceptionHandler(HttpServerErrorException.class)
    ResponseEntity<ProblemDetail> handleNoInstance(HttpServerErrorException exception, HttpServletRequest request) {
        if (!exception.getStatusCode().isSameCodeAs(HttpStatus.SERVICE_UNAVAILABLE)) {
            return handleUnexpected(exception, request);
        }
        log.warn("No available instance for {} {}", request.getMethod(), request.getRequestURI());
        return respond(request, HttpStatus.SERVICE_UNAVAILABLE, SERVICE_UNAVAILABLE, UNAVAILABLE_DETAIL);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ProblemDetail> handleNoRoute(NoResourceFoundException exception, HttpServletRequest request) {
        return respond(request, HttpStatus.NOT_FOUND, "NOT_FOUND", "The requested resource does not exist.");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleUnexpected(Exception exception, HttpServletRequest request) {
        log.error("Unexpected error while routing the request", exception);
        return respond(request, HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "An unexpected error occurred.");
    }

    private ResponseEntity<ProblemDetail> respond(HttpServletRequest request, HttpStatus status, String code,
                                                  String detail) {
        return ResponseEntity.status(status)
                .body(Problems.of(status, code, detail, request.getRequestURI(), currentTrace.traceId()));
    }

    private static boolean causedByTimeout(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SocketTimeoutException) {
                return true;
            }
        }
        return false;
    }
}
