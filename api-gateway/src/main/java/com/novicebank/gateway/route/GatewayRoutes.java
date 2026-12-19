package com.novicebank.gateway.route;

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
    RouterFunction<ServerResponse> accountRoutes() {
        return serviceRoute("accounts", "/api/v1/accounts/**", "account-service");
    }

    @Bean
    RouterFunction<ServerResponse> transferRoutes() {
        return serviceRoute("transfers", "/api/v1/transfers/**", "transfer-service");
    }

    @Bean
    RouterFunction<ServerResponse> manualReviewRoutes() {
        return serviceRoute("manual-reviews", "/api/v1/manual-reviews/**", "transfer-service");
    }

    private static RouterFunction<ServerResponse> serviceRoute(String id, String pathPattern, String serviceId) {
        return route(id)
                .route(path(pathPattern), http())
                .filter(new RetryOnRefusedConnection())
                .filter(lb(serviceId))
                .build();
    }
}
