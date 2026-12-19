package com.novicebank.clearing.web.error;

import com.novicebank.clearing.service.InvalidSettlementException;
import com.novicebank.clearing.service.NetworkUnavailableException;
import com.novicebank.clearing.service.PaymentAlreadySettledException;
import com.novicebank.clearing.service.PaymentNotFoundException;
import com.novicebank.clearing.service.ReferenceConflictException;
import com.novicebank.clearing.service.ResponseLostException;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.net.URI;
import java.util.List;

@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    private static final String VALIDATION_FAILED = "VALIDATION_FAILED";
    private static final String INVALID_FIELDS = "The request contains invalid fields.";

    private final CurrentTrace currentTrace;

    ApiExceptionHandler(CurrentTrace currentTrace) {
        this.currentTrace = currentTrace;
    }

    @ExceptionHandler(PaymentNotFoundException.class)
    ResponseEntity<ProblemDetail> handleNotFound(PaymentNotFoundException exception, HttpServletRequest request) {
        return respond(request, Problems.of(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", exception.getMessage()));
    }

    @ExceptionHandler(ReferenceConflictException.class)
    ResponseEntity<ProblemDetail> handleConflict(ReferenceConflictException exception, HttpServletRequest request) {
        return respond(request, Problems.of(HttpStatus.CONFLICT, "REFERENCE_CONFLICT", exception.getMessage()));
    }

    @ExceptionHandler(PaymentAlreadySettledException.class)
    ResponseEntity<ProblemDetail> handleSettled(PaymentAlreadySettledException exception,
                                                HttpServletRequest request) {
        return respond(request, Problems.of(HttpStatus.CONFLICT, "PAYMENT_ALREADY_SETTLED", exception.getMessage()));
    }

    @ExceptionHandler(NetworkUnavailableException.class)
    ResponseEntity<ProblemDetail> handleUnavailable(NetworkUnavailableException exception,
                                                    HttpServletRequest request) {
        return respond(request,
                Problems.of(HttpStatus.SERVICE_UNAVAILABLE, "NETWORK_UNAVAILABLE", exception.getMessage()));
    }

    @ExceptionHandler(ResponseLostException.class)
    ResponseEntity<ProblemDetail> handleLostResponse(ResponseLostException exception, HttpServletRequest request) {
        return respond(request, Problems.of(HttpStatus.GATEWAY_TIMEOUT, "RESPONSE_LOST", exception.getMessage()));
    }

    @ExceptionHandler(InvalidSettlementException.class)
    ResponseEntity<ProblemDetail> handleInvalidSettlement(InvalidSettlementException exception,
                                                          HttpServletRequest request) {
        return respond(request, invalidFields(List.of(new FieldViolation(exception.field(), exception.getMessage()))));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleUnexpected(Exception exception, HttpServletRequest request) {
        log.error("Unexpected error while processing the request", exception);
        return respond(request,
                Problems.of(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "An unexpected error occurred."));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        List<FieldViolation> violations = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldViolation(error.getField(), String.valueOf(error.getDefaultMessage())))
                .toList();
        return handleExceptionInternal(exception, invalidFields(violations), headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException exception, HttpHeaders headers,
                                                        HttpStatusCode status, WebRequest request) {
        String field = exception instanceof MethodArgumentTypeMismatchException mismatch
                ? mismatch.getName()
                : String.valueOf(exception.getPropertyName());
        return handleExceptionInternal(exception,
                invalidFields(List.of(new FieldViolation(field, "has an invalid format"))), headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException exception,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        ProblemDetail problem = Problems.of(status, "MALFORMED_REQUEST", "The request body could not be read.");
        return handleExceptionInternal(exception, problem, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleNoResourceFoundException(NoResourceFoundException exception,
                                                                    HttpHeaders headers, HttpStatusCode status,
                                                                    WebRequest request) {
        ProblemDetail problem = Problems.of(status, "NOT_FOUND", "The requested resource does not exist.");
        return handleExceptionInternal(exception, problem, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(@Nullable Object body, HttpHeaders headers,
                                                          HttpStatusCode status, WebRequest request) {
        if (body instanceof ProblemDetail problem) {
            if (!Problems.hasCode(problem)) {
                Problems.applyCode(problem, Problems.defaultCode(status));
            }
            if (problem.getInstance() == null && request instanceof ServletWebRequest servletRequest) {
                problem.setInstance(URI.create(servletRequest.getRequest().getRequestURI()));
            }
            Problems.withTraceId(problem, currentTrace.traceId());
        }
        return super.createResponseEntity(body, headers, status, request);
    }

    private static ProblemDetail invalidFields(List<FieldViolation> violations) {
        return Problems.withViolations(Problems.of(HttpStatus.BAD_REQUEST, VALIDATION_FAILED, INVALID_FIELDS),
                violations);
    }

    private ResponseEntity<ProblemDetail> respond(HttpServletRequest request, ProblemDetail problem) {
        problem.setInstance(URI.create(request.getRequestURI()));
        Problems.withTraceId(problem, currentTrace.traceId());
        return ResponseEntity.status(problem.getStatus()).body(problem);
    }
}
