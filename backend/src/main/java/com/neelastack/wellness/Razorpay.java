package com.neelastack.wellness;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The few Razorpay calls this app needs. Secrets never leave the server. */
@Component
class Razorpay {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json;
    private final String url;
    private final String keyId;
    private final String keySecret;
    private final String webhookSecret;

    Razorpay(
            JsonMapper json,
            @Value("${app.razorpay.url}") String url,
            @Value("${app.razorpay.key-id}") String keyId,
            @Value("${app.razorpay.key-secret}") String keySecret,
            @Value("${app.razorpay.webhook-secret}") String webhookSecret) {
        this.json = json;
        this.url = url;
        this.keyId = keyId;
        this.keySecret = keySecret;
        this.webhookSecret = webhookSecret;
    }

    boolean enabled() {
        return !keyId.isBlank() && !keySecret.isBlank() && !webhookSecret.isBlank();
    }

    String keyId() {
        return keyId;
    }

    String createOrder(int amount) {
        String body = json.writeValueAsString(Map.of("amount", amount, "currency", "INR", "capture", "automatic"));
        return send(request("/v1/orders")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))).path("id").asString("");
    }

    JsonNode plan(String id) { return send(request("/v1/plans/"+id)); }

    JsonNode subscribe(String plan,int count) {
        String body=json.writeValueAsString(Map.of("plan_id",plan,"quantity",1,"total_count",count,
                "customer_notify",true,"expire_by",java.time.Instant.now().plusSeconds(86400).getEpochSecond()));
        return send(request("/v1/subscriptions").header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    JsonNode subscription(String id){return send(request("/v1/subscriptions/"+id));}
    JsonNode pauseOrResume(String id,boolean pause){
        String operation=pause?"pause":"resume";
        return send(request("/v1/subscriptions/"+id+"/"+operation).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of(operation+"_at","now")))));
    }
    JsonNode cancelSubscription(String id,boolean later) {
        return send(request("/v1/subscriptions/"+id+"/cancel").header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("cancel_at_cycle_end",later)))));
    }

    JsonNode payment(String paymentId) {
        return send(request("/v1/payments/" + paymentId));
    }

    JsonNode paymentsFor(String orderId) {
        return send(request("/v1/orders/" + orderId + "/payments"));
    }

    JsonNode refundsFor(String paymentId, int skip) {
        return send(request("/v1/payments/" + paymentId + "/refunds?count=100&skip=" + skip));
    }

    JsonNode refund(String paymentId, int amount, String receipt) {
        String body=json.writeValueAsString(Map.of("amount",amount,"receipt",receipt,"speed","normal"));
        return send(request("/v1/payments/" + paymentId + "/refund")
                .header("Content-Type","application/json")
                .header("X-Refund-Idempotency",receipt)
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    boolean signedByCheckout(String orderId, String paymentId, String signature) {
        return matches(keySecret, (orderId + "|" + paymentId).getBytes(StandardCharsets.UTF_8), signature);
    }

    boolean signedByWebhook(byte[] body, String signature) {
        return matches(webhookSecret, body, signature);
    }

    private HttpRequest.Builder request(String path) {
        String login = Base64.getEncoder().encodeToString((keyId + ":" + keySecret).getBytes(StandardCharsets.UTF_8));
        return HttpRequest.newBuilder(URI.create(url + path))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Basic " + login);
    }

    private JsonNode send(HttpRequest.Builder request) {
        try {
            HttpResponse<String> res = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 == 2) {
                return json.readTree(res.body());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.io.IOException e) {
            // reported below
        }
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "payment_provider_unavailable");
    }

    static String sign(String secret, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean matches(String secret, byte[] data, String signature) {
        return signature != null && MessageDigest.isEqual(
                sign(secret, data).getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
    }
}
