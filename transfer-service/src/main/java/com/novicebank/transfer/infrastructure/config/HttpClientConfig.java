package com.novicebank.transfer.infrastructure.config;

import org.springframework.cloud.client.loadbalancer.BlockingLoadBalancerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
class HttpClientConfig {

    @Bean
    RestClient accountServiceRestClient(RestClient.Builder builder, AccountServiceProperties properties,
                                        BlockingLoadBalancerInterceptor loadBalancer) {
        return builder
                .baseUrl(properties.baseUrl().toString())
                .requestFactory(requestFactory(properties.connectTimeout(), properties.readTimeout()))
                .requestInterceptor(loadBalancer)
                .build();
    }

    @Bean
    RestClient clearingNetworkSubmitRestClient(RestClient.Builder builder, ClearingNetworkProperties properties) {
        return builder
                .baseUrl(properties.baseUrl().toString())
                .requestFactory(requestFactory(properties.connectTimeout(), properties.submitTimeout()))
                .build();
    }

    @Bean
    RestClient clearingNetworkQueryRestClient(RestClient.Builder builder, ClearingNetworkProperties properties) {
        return builder
                .baseUrl(properties.baseUrl().toString())
                .requestFactory(requestFactory(properties.connectTimeout(), properties.queryTimeout()))
                .build();
    }

    private static JdkClientHttpRequestFactory requestFactory(Duration connectTimeout, Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        return requestFactory;
    }
}
