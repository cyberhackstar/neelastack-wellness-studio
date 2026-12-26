package com.neelastack.wellness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Uses a local stand-in for Razorpay; no real payment service is called. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "ADMIN_PASSWORD=test-only",
            "app.rate-limit-per-minute=1000",
            "app.razorpay.key-id=rzp_test_fake",
            "app.razorpay.key-secret=fake-secret",
            "app.razorpay.webhook-secret=fake-webhook-secret"
        })
class PaymentTest {
    private static HttpServer fake;
    private static volatile String paymentStatus = "captured";

    @DynamicPropertySource
    static void razorpay(DynamicPropertyRegistry registry) throws IOException {
        fake = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        fake.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String reply = path.equals("/v1/orders")
                    ? "{\"id\":\"order_TEST1\"}"
                    : "{\"status\":\"" + paymentStatus + "\",\"order_id\":\"order_TEST1\",\"amount\":79900}";
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        fake.start();
        registry.add("app.razorpay.url", () -> "http://127.0.0.1:" + fake.getAddress().getPort());
    }

    @AfterAll
    static void stop() {
        fake.stop(0);
    }

    @Autowired JdbcTemplate jdbc;
    @Value("${local.server.port}") int port;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM payment_order");
        paymentStatus = "captured";
    }

    private HttpResponse<String> post(String path, String body, String signature) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (signature != null) {
            request.header("X-Razorpay-Signature", signature);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void order() throws Exception {
        var res = post("/api/payments/order",
                "{\"slug\":\"mindful-reset\",\"name\":\"Priya\",\"phone\":\"+919876543210\",\"consent\":true,\"amount\":1}", null);
        assertEquals(201, res.statusCode());
        assertTrue(res.body().contains("79900"), "price must come from the server");
    }

    private String status() {
        return jdbc.queryForObject("SELECT status FROM payment_order", String.class);
    }

    private static String checkout(String signature) {
        return "{\"orderId\":\"order_TEST1\",\"paymentId\":\"pay_TEST1\",\"signature\":\"" + signature + "\"}";
    }

    private static String valid() {
        return Razorpay.sign("fake-secret", "order_TEST1|pay_TEST1".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void marksPaidOnlyForAGenuineCapturedPayment() throws Exception {
        order();
        assertEquals(400, post("/api/payments/verify", checkout("forged"), null).statusCode());
        assertEquals("pending", status());
        paymentStatus = "authorized";
        assertTrue(post("/api/payments/verify", checkout(valid()), null).body().contains("pending"));
        assertEquals("pending", status());
        paymentStatus = "captured";
        assertTrue(post("/api/payments/verify", checkout(valid()), null).body().contains("paid"));
        assertEquals("paid", status());
    }

    @Test
    void webhookNeedsASignatureAndTheRightAmountAndCanRepeat() throws Exception {
        jdbc.update("DELETE FROM settled_refund");
        order();
        String event = "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":"
                + "{\"id\":\"pay_TEST1\",\"order_id\":\"order_TEST1\",\"amount\":79900}}}}";
        assertEquals(400, post("/api/payments/webhook", event, "forged").statusCode());
        String cheap = event.replace("79900", "100");
        post("/api/payments/webhook", cheap, Razorpay.sign("fake-webhook-secret", cheap.getBytes(StandardCharsets.UTF_8)));
        assertEquals("pending", status());
        String signature = Razorpay.sign("fake-webhook-secret", event.getBytes(StandardCharsets.UTF_8));
        assertEquals(200, post("/api/payments/webhook", event, signature).statusCode());
        assertEquals(200, post("/api/payments/webhook", event, signature).statusCode());
        assertEquals("paid", status());
    }

    @Test void refundsCanArriveBeforeCaptureAndRepeat() throws Exception {
        jdbc.update("DELETE FROM settled_refund");
        order();
        String event = """
            {"event":"refund.processed","payload":{"refund":{"entity":{"id":"rfnd_first",
            "payment_id":"pay_TEST1","status":"processed","currency":"INR","amount":39950}}}}
            """;
        String url="/api/payments/webhook";
        assertEquals(400,post(url,event,"forged").statusCode());
        for(int i=0;i<2;i++) assertEquals(200,post(url,event,
            Razorpay.sign("fake-webhook-secret",event.getBytes(StandardCharsets.UTF_8))).statusCode());
        paymentStatus="captured";
        post("/api/payments/verify",checkout(valid()),null);
        String sql="SELECT display_status FROM purchase_summary";
        assertEquals("partial",jdbc.queryForObject(sql,String.class));
        String second=event.replace("rfnd_first","rfnd_second");
        post(url,second,Razorpay.sign("fake-webhook-secret",second.getBytes(StandardCharsets.UTF_8)));
        assertEquals("refunded",jdbc.queryForObject(sql,String.class));
        jdbc.update("DELETE FROM settled_refund");
    }
}
