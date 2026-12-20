package com.novicebank.gateway.ratelimit;

import com.novicebank.gateway.error.CurrentTrace;
import com.novicebank.gateway.ratelimit.RateLimitFilter.Rule;
import com.novicebank.gateway.ratelimit.RateLimitProperties.Limit;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.function.RequestPredicate;
import org.springframework.web.servlet.function.RequestPredicates;

import java.time.Clock;
import java.util.List;

@Configuration(proxyBeanMethods = false)
class RateLimitConfig {

    private static final String REJECTED_METRIC = "gateway.rate_limit.rejected";

    private static final String TRANSFERS_PATH = "/api/v1/transfers";

    @Bean
    Clock rateLimitClock() {
        return Clock.systemUTC();
    }

    @Bean
    RateLimitFilter rateLimitFilter(RateLimitProperties properties, CurrentTrace currentTrace, MeterRegistry meters,
                                    Clock clock) {
        return new RateLimitFilter(List.of(
                rule("transfer-creation", RequestPredicates.POST(TRANSFERS_PATH), properties.transferCreation(),
                        clock, meters),
                rule("general", RequestPredicates.all(), properties.general(), clock, meters)),
                currentTrace);
    }

    private static Rule rule(String name, RequestPredicate appliesTo, Limit limit, Clock clock, MeterRegistry meters) {
        Counter rejections = Counter.builder(REJECTED_METRIC)
                .description("Requests rejected because the user exceeded a rate limit")
                .tag("limit", name)
                .register(meters);
        return new Rule(appliesTo, new RateLimiter(limit, clock), rejections);
    }
}
