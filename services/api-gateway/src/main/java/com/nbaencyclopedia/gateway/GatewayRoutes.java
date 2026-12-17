package com.nbaencyclopedia.gateway;

import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.stripPrefix;
import static org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.uri;
import static org.springframework.cloud.gateway.server.mvc.filter.CircuitBreakerFilterFunctions.circuitBreaker;
import static org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route;
import static org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http;
import static org.springframework.web.servlet.function.RequestPredicates.path;

import java.net.URI;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * One route per service:  /api/{service}/**  ->  {service url}/**
 *
 *   stripPrefix(2)  removes "/api/{service}", so services don't know the gateway exists
 *   circuitBreaker  one breaker per service; when it is open (the service keeps failing),
 *                   requests fail fast with a 503 Problem Details instead of piling up
 *
 * The gateway does NOT check tokens. It passes the Authorization header through and each
 * service validates the JWT itself, so a service is never exposed just because a route is wrong.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GatewayRoutes.ServiceUrls.class)
class GatewayRoutes {

    @ConfigurationProperties("gateway")
    record ServiceUrls(Map<String, URI> services) {}

    @Bean
    RouterFunction<ServerResponse> serviceRoutes(ServiceUrls urls) {
        RouterFunction<ServerResponse> all = null;
        for (Map.Entry<String, URI> service : urls.services().entrySet()) {
            String name = service.getKey();
            RouterFunction<ServerResponse> one = route(name)
                    .route(path("/api/" + name + "/**"), http())
                    .before(uri(service.getValue()))
                    .before(stripPrefix(2))
                    .filter(circuitBreaker(name, URI.create("forward:/fallback/" + name)))
                    .build();
            all = all == null ? one : all.and(one);
        }
        return all != null ? all : RouterFunctions.route().build();
    }
}
