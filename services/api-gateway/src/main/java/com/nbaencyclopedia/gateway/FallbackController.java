package com.nbaencyclopedia.gateway;

import java.net.URI;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Where an open or failing circuit breaker forwards to: a 503 in RFC 9457 Problem Details form. */
@RestController
class FallbackController {

    @RequestMapping("/fallback/{service}")
    ProblemDetail serviceUnavailable(@PathVariable String service) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The " + service + " service is not responding. Try again shortly.");
        problem.setType(URI.create("https://nba-encyclopedia.local/problems/service-unavailable"));
        problem.setTitle("Service unavailable");
        return problem;
    }
}
