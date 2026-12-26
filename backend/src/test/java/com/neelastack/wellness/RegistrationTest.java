package com.neelastack.wellness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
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
    @Autowired StudioGrowth growth;
    @Test @org.springframework.transaction.annotation.Transactional
    void interestConsentAttributionAndSuppression(){
        jdbc.update("UPDATE studio_automation SET interest=true");
        for(int i=0;i<2;i++)service.register(new RegistrationRequest("interest","Yoga",null,"Student",
            "+91912345678"+i,"ask"+i+"@example.invalid",true,i==1,"Instagram","morning"));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM registration WHERE followup_at IS NOT NULL",Integer.class));
        jdbc.update("UPDATE registration SET followup_at=now() WHERE followup_at IS NOT NULL");
        String q="SELECT count(*) FROM eligible_followups WHERE kind='interest'";
        assertEquals(1,jdbc.queryForObject(q,Integer.class));
        jdbc.update("INSERT INTO followup_stop(email) VALUES('ask1@example.invalid')");
        assertEquals(0,jdbc.queryForObject(q,Integer.class));
        assertTrue(growth.growth().get("campaigns").toString().contains("registrations=2"));
    }

    @Test @org.springframework.transaction.annotation.Transactional
    void publishedCampaignRespectsDatesAndCoupon(){
        var now=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        growth.offer(new StudioGrowth.Offer("RESET",15,now,now));
        var active=new StudioGrowth.Promotion("launch","Try yoga","Small group","mindful-reset","RESET",now,now,true);
        growth.save(active);
        assertTrue(growth.published().stream().anyMatch(r->"launch".equals(r.get("tag"))));
        growth.save(new StudioGrowth.Promotion("launch","Try yoga","","mindful-reset","RESET",now,now,false));
        assertTrue(growth.published().stream().noneMatch(r->"launch".equals(r.get("tag"))));
        assertThrows(ResponseStatusException.class,()->growth.save(new StudioGrowth.Promotion("late","Try yoga","","mindful-reset","RESET",now,now.plusDays(1),true)));
        assertThrows(ResponseStatusException.class,()->growth.target(0));
        growth.save(active); growth.remove("RESET");
        assertTrue(growth.published().stream().noneMatch(r->"launch".equals(r.get("tag"))));
    }

    @Autowired RegistrationService service;
    @Autowired RegistrationRepository registrations;
    @Autowired JdbcTemplate jdbc;
    @Value("${local.server.port}") int port;

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM registration");
        jdbc.update("UPDATE batch SET capacity = 30");
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void challengeFollowupRequiresExplicitPermissionAndStopsAfterOptOut(){
        jdbc.update("UPDATE studio_automation SET challenge=true");
        for(boolean consent:new boolean[]{false,true})service.register(new RegistrationRequest("challenge","Yoga","am",
            "Trial",consent?"+919123456789":"+919123456788",consent?"trial@example.invalid":"other@example.invalid",true,consent));
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM registration WHERE followup_at IS NOT NULL",Integer.class));
        jdbc.update("UPDATE registration SET followup_at=now()-interval '1 minute' WHERE followup_at IS NOT NULL");
        assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM eligible_followups WHERE kind='challenge'",Integer.class));
        jdbc.update("INSERT INTO followup_stop(email) VALUES('trial@example.invalid')");
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM eligible_followups WHERE kind='challenge'",Integer.class));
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

    private int admin(String method, String path, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString("admin:test-only".getBytes()))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    @Test
    void adminManagesClassesAndSignUps() throws Exception {
        var slot = "{\"day\":1,\"time\":\"09:15\",\"name\":\"Test Class\",\"min\":30,\"level\":\"All levels\"}";
        assertEquals(401, call("/api/admin/classes", slot).statusCode());
        assertEquals(400, admin("POST", "/api/admin/classes", slot.replace("09:15", "25:00")));
        assertEquals(201, admin("POST", "/api/admin/classes", slot));
        assertTrue(call("/api/classes", null).body().contains("Test Class"));
        Long classId = jdbc.queryForObject("SELECT id FROM class_slot WHERE name = 'Test Class'", Long.class);
        assertEquals(204, admin("DELETE", "/api/admin/classes/" + classId, null));

        jdbc.update("UPDATE batch SET capacity = 1 WHERE id = 'am'");
        service.register(challenge("+919876543210"));
        Long id = jdbc.queryForObject("SELECT id FROM registration", Long.class);
        assertEquals(204, admin("PUT", "/api/admin/registrations/" + id, "{\"status\":\"contacted\"}"));
        assertEquals(204, admin("DELETE", "/api/admin/registrations/" + id, null));
        service.register(challenge("+919111111111"));
        assertEquals(1, registrations.count());
    }

    @Test
    void csvCellsCannotBecomeFormulas() {
        assertEquals("\"'=1+1\"", ApiController.cell("=1+1"));
    }
}
