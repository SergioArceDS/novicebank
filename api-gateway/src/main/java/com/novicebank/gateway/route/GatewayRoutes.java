package com.novicebank.gateway.route;

import com.novicebank.gateway.ratelimit.RateLimitFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

import static org.springframework.cloud.gateway.server.mvc.filter.LoadBalancerFilterFunctions.lb;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;
import static org.springframework.cloud.gateway.server.mvc.predicate.GatewayRequestPredicates.path;

@Configuration(proxyBeanMethods = false)
class GatewayRoutes {

    @Bean
    RouterFunction<ServerResponse> accountRoutes(RateLimitFilter rateLimit) {
        return serviceRoute("accounts", "/api/v1/accounts/**", "account-service", rateLimit);
    }

    @Bean
    RouterFunction<ServerResponse> transferRoutes(RateLimitFilter rateLimit) {
        return serviceRoute("transfers", "/api/v1/transfers/**", "transfer-service", rateLimit);
    }

    @Bean
    RouterFunction<ServerResponse> manualReviewRoutes(RateLimitFilter rateLimit) {
        return serviceRoute("manual-reviews", "/api/v1/manual-reviews/**", "transfer-service", rateLimit);
    }

    private static RouterFunction<ServerResponse> serviceRoute(String id, String pathPattern, String serviceId,
                                                               RateLimitFilter rateLimit) {
        return route(id)
                .route(path(pathPattern), http())
                .filter(rateLimit)
                .filter(new RetryOnRefusedConnection())
                .filter(lb(serviceId))
                .build();
    }
}
