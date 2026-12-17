package com.nbaencyclopedia.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.sun.net.httpserver.HttpServer;

/**
 * Starts the real gateway plus a tiny fake "record" service, and checks that
 * routing strips the prefix and that a dead service gives a 503 Problem Details.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayRoutesTest {

    static HttpServer fakeRecordService;

    @LocalServerPort int port;

    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeAll
    static void startFakeService() throws IOException {
        fakeRecordService = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        // Echo back the path the service received, and whether the token came through.
        fakeRecordService.createContext("/", exchange -> {
            String body = exchange.getRequestURI().getPath() + " auth=" + exchange.getRequestHeaders().getFirst("Authorization");
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        fakeRecordService.start();
    }

    @AfterAll
    static void stopFakeService() {
        fakeRecordService.stop(0);
    }

    @DynamicPropertySource
    static void serviceUrls(DynamicPropertyRegistry registry) {
        registry.add("gateway.services.record", () -> "http://localhost:" + fakeRecordService.getAddress().getPort());
        registry.add("gateway.services.identity", () -> "http://localhost:1"); // nothing listens here
    }

    @Test
    void routesToTheServiceWithoutThePrefixAndKeepsTheToken() throws Exception {
        HttpResponse<String> response = get("/api/record/records/42", "Bearer abc");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("/records/42 auth=Bearer abc");
    }

    @Test
    void deadServiceGivesProblemDetails503() throws Exception {
        HttpResponse<String> response = get("/api/identity/users", null);
        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(response.body()).contains("\"title\":\"Service unavailable\"");
    }

    private HttpResponse<String> get(String path, String authorization) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
