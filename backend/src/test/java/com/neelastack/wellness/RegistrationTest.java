package com.neelastack.wellness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Runs against a real PostgreSQL (see the CI workflow) and wipes its tables. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"ADMIN_PASSWORD=test-only", "app.rate-limit-per-minute=1000"})
class RegistrationTest {
    @Autowired RegistrationService service;
    @Autowired RegistrationRepository registrations;
    @Autowired JdbcTemplate jdbc;
    @Value("${local.server.port}") int port;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM registration");
        jdbc.update("UPDATE batch SET capacity = 30");
    }

    private static RegistrationRequest challenge(String phone) {
        return new RegistrationRequest("challenge", "Free 14-Day Challenge", "am", "Priya", phone, "", true);
    }

    private HttpResponse<String> call(String path, String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (body != null) {
            builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        }
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void neverOverfillsABatchUnderConcurrentSignUps() throws Exception {
        jdbc.update("UPDATE batch SET capacity = 5 WHERE id = 'am'");
        try (var pool = Executors.newFixedThreadPool(8)) {
            var tasks = IntStream.range(0, 20).mapToObj(i -> pool.submit(() -> {
                try {
                    service.register(challenge("+91900000" + (1000 + i)));
                } catch (ResponseStatusException full) {
                    assertEquals(409, full.getStatusCode().value());
                }
            })).toList();
            for (var t : tasks) {
                t.get();
            }
        }
        assertEquals(5, registrations.count());
        assertThrows(ResponseStatusException.class, () -> service.register(challenge("+919111111111")));
    }

    @Test
    void repeatSignUpIsStoredOnce() {
        service.register(challenge("+91 98765 43210"));
        service.register(challenge("+919876543210"));
        assertEquals(1, registrations.count());
    }

    @Test
    void rejectsInvalidInputAndProtectsTheAdminList() throws Exception {
        var noConsent = "{\"kind\":\"interest\",\"offer\":\"Yoga\",\"name\":\"A\",\"phone\":\"+919876543210\",\"consent\":false}";
        assertEquals(400, call("/api/registrations", noConsent).statusCode());
        assertEquals(201, call("/api/registrations", noConsent.replace("false", "true")).statusCode());
        assertEquals(401, call("/api/admin/registrations", null).statusCode());
        assertTrue(call("/api/challenge/batches", null).body().contains("seatsLeft"));
    }

    @Test
    void csvCellsCannotBecomeFormulas() {
        assertEquals("\"'=1+1\"", ApiController.cell("=1+1"));
    }
}
