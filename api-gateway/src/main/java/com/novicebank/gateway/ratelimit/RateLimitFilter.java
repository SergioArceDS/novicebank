package com.novicebank.gateway.ratelimit;

import com.novicebank.gateway.error.CurrentTrace;
import com.novicebank.gateway.error.Problems;
import com.novicebank.gateway.ratelimit.RateLimiter.Decision;
import io.micrometer.core.instrument.Counter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.servlet.function.HandlerFilterFunction;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.RequestPredicate;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

import java.security.Principal;
import java.util.List;
import java.util.Optional;

public final class RateLimitFilter implements HandlerFilterFunction<ServerResponse, ServerResponse> {

    private static final String CODE = "TOO_MANY_REQUESTS";

    private final List<Rule> rules;
    private final CurrentTrace currentTrace;

    RateLimitFilter(List<Rule> rules, CurrentTrace currentTrace) {
        this.rules = List.copyOf(rules);
        this.currentTrace = currentTrace;
    }

    @Override
    public ServerResponse filter(ServerRequest request, HandlerFunction<ServerResponse> next) throws Exception {
        Optional<String> subject = request.principal().map(Principal::getName);
        if (subject.isEmpty()) {
            return next.handle(request);
        }
        for (Rule rule : rules) {
            if (rule.appliesTo().test(request)) {
                Decision decision = rule.limiter().tryAcquire(subject.get());
                if (!decision.allowed()) {
                    rule.rejections().increment();
                    return tooManyRequests(request, decision.retryAfterSeconds());
                }
            }
        }
        return next.handle(request);
    }

    private ServerResponse tooManyRequests(ServerRequest request, long retryAfterSeconds) {
        ProblemDetail problem = Problems.of(HttpStatus.TOO_MANY_REQUESTS, CODE,
                "Too many requests. Try again in " + retryAfterSeconds + " seconds.", request.path(),
                currentTrace.traceId());
        return ServerResponse.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds))
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(Problems.asMap(problem));
    }

    record Rule(RequestPredicate appliesTo, RateLimiter limiter, Counter rejections) {
    }
}
