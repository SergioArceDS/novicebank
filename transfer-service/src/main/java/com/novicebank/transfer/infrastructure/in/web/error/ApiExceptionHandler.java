package com.novicebank.transfer.infrastructure.in.web.error;

import com.novicebank.transfer.application.exception.IdempotencyKeyReusedException;
import com.novicebank.transfer.application.exception.IdempotencyRequestInProgressException;
import com.novicebank.transfer.application.exception.InvalidRequestException;
import com.novicebank.transfer.domain.shared.ConflictException;
import com.novicebank.transfer.domain.shared.DomainException;
import com.novicebank.transfer.domain.shared.ResourceNotFoundException;
import com.novicebank.transfer.domain.transfer.ResolutionConflictsWithNetworkException;
import com.novicebank.transfer.infrastructure.in.web.ApiHeaders;
import com.novicebank.transfer.infrastructure.in.web.InvalidCursorException;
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
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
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
    private static final String NETWORK_STATUS = "networkStatus";

    private final CurrentTrace currentTrace;

    ApiExceptionHandler(CurrentTrace currentTrace) {
        this.currentTrace = currentTrace;
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    ResponseEntity<ProblemDetail> handleNotFound(ResourceNotFoundException exception, HttpServletRequest request) {
        return respond(request, HttpStatus.NOT_FOUND, exception.code(), exception.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    ResponseEntity<ProblemDetail> handleConflict(ConflictException exception, HttpServletRequest request) {
        return respond(request, HttpStatus.CONFLICT, exception.code(), exception.getMessage());
    }

    @ExceptionHandler(ResolutionConflictsWithNetworkException.class)
    ResponseEntity<ProblemDetail> handleResolutionConflict(ResolutionConflictsWithNetworkException exception,
                                                           HttpServletRequest request) {
        ProblemDetail problem = Problems.of(HttpStatus.CONFLICT, exception.code(), exception.getMessage());
        problem.setProperty(NETWORK_STATUS, exception.networkStatus());
        return respond(request, problem);
    }

    @ExceptionHandler(DomainException.class)
    ResponseEntity<ProblemDetail> handleBusinessRule(DomainException exception, HttpServletRequest request) {
        return respond(request, HttpStatus.UNPROCESSABLE_CONTENT, exception.code(), exception.getMessage());
    }

    @ExceptionHandler(InvalidRequestException.class)
    ResponseEntity<ProblemDetail> handleInvalidRequest(InvalidRequestException exception,
                                                       HttpServletRequest request) {
        return respond(request, invalidFields(new FieldViolation(exception.field(), exception.getMessage())));
    }

    @ExceptionHandler(InvalidCursorException.class)
    ResponseEntity<ProblemDetail> handleInvalidCursor(InvalidCursorException exception, HttpServletRequest request) {
        return respond(request, invalidFields(new FieldViolation("cursor", exception.getMessage())));
    }

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    ResponseEntity<ProblemDetail> handleKeyReused(IdempotencyKeyReusedException exception,
                                                  HttpServletRequest request) {
        return respond(request, HttpStatus.UNPROCESSABLE_CONTENT, "IDEMPOTENCY_KEY_REUSED", exception.getMessage());
    }

    @ExceptionHandler(IdempotencyRequestInProgressException.class)
    ResponseEntity<ProblemDetail> handleRequestInProgress(IdempotencyRequestInProgressException exception,
                                                          HttpServletRequest request) {
        log.warn("Rejected a request whose idempotency key is still held by another request");
        ProblemDetail problem = Problems.of(HttpStatus.CONFLICT, "IDEMPOTENCY_REQUEST_IN_PROGRESS",
                exception.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .header(HttpHeaders.RETRY_AFTER, "1")
                .body(withInstance(request, problem));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleUnexpected(Exception exception, HttpServletRequest request) {
        log.error("Unexpected error while processing the request", exception);
        return respond(request, HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "An unexpected error occurred.");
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
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException exception,
                                                                            HttpHeaders headers,
                                                                            HttpStatusCode status,
                                                                            WebRequest request) {
        List<FieldViolation> violations = exception.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> new FieldViolation(result.getMethodParameter().getParameterName(),
                                String.valueOf(error.getDefaultMessage()))))
                .toList();
        return handleExceptionInternal(exception, invalidFields(violations), headers, HttpStatus.BAD_REQUEST, request);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException exception, HttpHeaders headers,
                                                        HttpStatusCode status, WebRequest request) {
        String field = exception instanceof MethodArgumentTypeMismatchException mismatch
                ? mismatch.getName()
                : String.valueOf(exception.getPropertyName());
        return handleExceptionInternal(exception,
                invalidFields(new FieldViolation(field, "has an invalid format")), headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException exception,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        ProblemDetail problem = Problems.of(status, "MALFORMED_REQUEST", "The request body could not be read.");
        return handleExceptionInternal(exception, problem, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleServletRequestBindingException(ServletRequestBindingException exception,
                                                                          HttpHeaders headers,
                                                                          HttpStatusCode status,
                                                                          WebRequest request) {
        if (exception instanceof MissingRequestHeaderException missingHeader
                && ApiHeaders.IDEMPOTENCY_KEY.equalsIgnoreCase(missingHeader.getHeaderName())) {
            ProblemDetail problem = Problems.of(status, "IDEMPOTENCY_KEY_MISSING",
                    "The " + ApiHeaders.IDEMPOTENCY_KEY + " header is required for this operation.");
            return handleExceptionInternal(exception, problem, headers, status, request);
        }
        return super.handleServletRequestBindingException(exception, headers, status, request);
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

    private static ProblemDetail invalidFields(FieldViolation violation) {
        return invalidFields(List.of(violation));
    }

    private static ProblemDetail invalidFields(List<FieldViolation> violations) {
        return Problems.withViolations(Problems.of(HttpStatus.BAD_REQUEST, VALIDATION_FAILED, INVALID_FIELDS),
                violations);
    }

    private ResponseEntity<ProblemDetail> respond(HttpServletRequest request, HttpStatus status, String code,
                                                  String detail) {
        return respond(request, Problems.of(status, code, detail));
    }

    private ResponseEntity<ProblemDetail> respond(HttpServletRequest request, ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus()).body(withInstance(request, problem));
    }

    private ProblemDetail withInstance(HttpServletRequest request, ProblemDetail problem) {
        problem.setInstance(URI.create(request.getRequestURI()));
        return Problems.withTraceId(problem, currentTrace.traceId());
    }
}
