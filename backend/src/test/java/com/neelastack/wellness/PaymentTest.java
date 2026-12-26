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
            "ADMIN_PASSWORD=test-only", "REFUNDS_ENABLED=true","PLAN_ESSENTIAL=plan_demo",
            "PLAN_ESSENTIAL_QUARTERLY=plan_quarter","PLAN_ESSENTIAL_ANNUAL=plan_year",
            "app.rate-limit-per-minute=1000",
            "app.razorpay.key-id=rzp_test_fake",
            "app.razorpay.key-secret=fake-secret",
            "app.razorpay.webhook-secret=fake-webhook-secret"
        })
class PaymentTest {
    private static HttpServer fake;
    @Autowired StudioAutomation automation;
    @Autowired Memberships memberships;
    @Autowired PaymentReview review;
    @Autowired PaymentController ledger;
    private static volatile String refundList;
    private static volatile boolean timeout;
    private static final java.util.concurrent.atomic.AtomicInteger sent=new java.util.concurrent.atomic.AtomicInteger();
    private static final String PAYMENT="""
        {"id":"pay_TEST1","order_id":"order_TEST1","amount":79900,"currency":"INR","status":"captured"}
        """;
    private static String settled(String receipt) {
        return """
            {"id":"rfnd_TEST","payment_id":"pay_TEST1","currency":"INR","amount":10000,"status":"processed","receipt":"%s"}
            """.formatted(receipt);
    }
    private static volatile String paymentStatus = "captured";

    @DynamicPropertySource
    static void razorpay(DynamicPropertyRegistry registry) throws IOException {
        fake = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        fake.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String reply=switch(path) {
                case "/v1/plans/plan_demo" -> "{\"period\":\"monthly\",\"interval\":1,\"item\":{\"amount\":99900,\"currency\":\"INR\"}}";
                case "/v1/plans/plan_quarter" -> "{\"period\":\"quarterly\",\"interval\":1,\"item\":{\"amount\":275700,\"currency\":\"INR\"}}";
                case "/v1/plans/plan_year" -> "{\"period\":\"yearly\",\"interval\":1,\"item\":{\"amount\":995000,\"currency\":\"INR\"}}";
                case "/v1/subscriptions" -> {
                    String body=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
                    String plan=body.contains("plan_year")?"plan_year":body.contains("plan_quarter")?"plan_quarter":"plan_demo";
                    int expected=plan.equals("plan_year")?2:plan.equals("plan_quarter")?4:12;
                    if(!body.contains("\"total_count\":"+expected))yield "{}";
                    yield "{\"plan_id\":\""+plan+"\",\"id\":\"sub_test\",\"short_url\":\"https://rzp.io/rzp/sample\"}";
                }
                case "/v1/subscriptions/sub_test","/v1/subscriptions/sub_test/resume" -> "{\"id\":\"sub_test\",\"plan_id\":\"plan_demo\",\"status\":\"active\"}";
                case "/v1/subscriptions/sub_test/pause" -> "{\"id\":\"sub_test\",\"plan_id\":\"plan_demo\",\"status\":\"paused\"}";
                case "/v1/subscriptions/sub_test/cancel" -> "{\"id\":\"sub_test\",\"status\":\"cancelled\"}";
                case "/v1/orders" -> "{\"id\":\"order_TEST1\"}";
                case "/v1/orders/order_TEST1/payments" -> "{\"items\":["+PAYMENT.replace("captured",paymentStatus)+"]}";
                case "/v1/payments/pay_TEST1/refunds" -> "{\"items\":["+refundList+"]}";
                case "/v1/payments/pay_TEST1/refund" -> {
                    sent.incrementAndGet();
                    String receipt=exchange.getRequestHeaders().getFirst("X-Refund-Idempotency");
                    String body=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
                    if(receipt==null || !body.contains(receipt) || !body.contains("10000")) yield "{}";
                    refundList=settled(receipt);
                    yield timeout ? "{}" : refundList;
                }
                default -> PAYMENT.replace("captured",paymentStatus);
            };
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
        jdbc.update("DELETE FROM renewal");
        jdbc.update("DELETE FROM recurring");
        jdbc.update("DELETE FROM refund_request");
        jdbc.update("DELETE FROM settled_refund");
        jdbc.update("DELETE FROM payment_order");
        refundList="";
        timeout=false;
        sent.set(0);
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

    @Test @org.springframework.transaction.annotation.Transactional
    void referralRewardFollowsOptInAndRefunds(){
        jdbc.update("INSERT INTO referral(email,code) VALUES('guide@example.com','invite')");
        String query="SELECT count(*) FROM lesson_access WHERE email='guide@example.com' AND slug='yoga-foundations'";
        for(int i=1;i<=3;i++)jdbc.update("""
            INSERT INTO payment_order(order_id,slug,amount,name,phone,email,status,payment_id,referrer)
            VALUES (?,'mindful-reset',79900,'Test','123',?,'paid',?,'invite')
            ""","order_r"+i,i+"@example.com","pay_r"+i);
        assertEquals(0,jdbc.queryForObject(query,Integer.class));
        jdbc.update("UPDATE studio_profile SET settings=jsonb_build_object('rewards','yes')");
        assertEquals(1,jdbc.queryForObject(query,Integer.class));
        jdbc.update("INSERT INTO settled_refund(refund_id,payment_id,amount) VALUES('rfnd_1','pay_r1',79900)");
        assertEquals(0,jdbc.queryForObject(query,Integer.class));
        jdbc.update("UPDATE studio_automation SET reward_target=2");
        assertEquals(1,jdbc.queryForObject(query,Integer.class));
    }

    @Test void recoveryUsesExistingOrderAndChecksProviderFirst() throws Exception {
        String email="recovery@example.invalid";
        jdbc.update("INSERT INTO student_session VALUES(?,?,now()+interval '1 hour')",StudentAccess.hash("retry"),email);
        jdbc.update("UPDATE studio_automation SET recovery=true");
        try{
            String body="""
              {"slug":"mindful-reset","name":"Priya","phone":"+919876543210","email":"recovery@example.invalid","consent":true,"followup":true}
              """;
            assertEquals(201,post("/api/payments/order",body,null).statusCode());
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM payment_order WHERE followup_at IS NOT NULL",Integer.class));
            jdbc.update("UPDATE payment_order SET followup_at=now()-interval '1 minute'");
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM eligible_followups WHERE kind='recovery'",Integer.class));
            paymentStatus="authorized";
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                ()->automation.recover("retry","order_TEST1"));
            paymentStatus="failed";
            assertEquals("order_TEST1",automation.recover("retry","order_TEST1").get("orderId"));
            paymentStatus="captured";
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                ()->automation.recover("retry","order_TEST1"));
            assertEquals("paid",status());
            assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM eligible_followups WHERE kind='recovery'",Integer.class));
        }finally{
            jdbc.update("DELETE FROM invoice WHERE email=?",email);
            jdbc.update("DELETE FROM student_session WHERE email=?",email);
            jdbc.update("UPDATE studio_automation SET recovery=false");
        }
    }

    @Test void packagePricingAndBillingTransitions() throws Exception {
        assertEquals(999500,ledger.quote(new PaymentController.Quote("personal-coaching","",5)).get("amount"));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
          ()->ledger.quote(new PaymentController.Quote("personal-coaching","",2)));
        String body="""
          {"slug":"personal-coaching","name":"Test","phone":"+919876543210","email":"pack@example.com","consent":true,"units":5,"expected":999500}
          """;
        assertEquals(201,post("/api/payments/order",body,null).statusCode());
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM free_units",Integer.class));
        ledger.markPaid("order_TEST1","pay_pack",999500);
        assertEquals(5,jdbc.queryForObject("SELECT count(*) FROM free_units",Integer.class));
        jdbc.update("INSERT INTO settled_refund(refund_id,payment_id,amount) VALUES('rfnd_pack','pay_pack',100)");
        assertEquals(0,jdbc.queryForObject("SELECT count(*) FROM free_units",Integer.class));
        jdbc.update("INSERT INTO student_session VALUES(?,?,now()+interval '1 hour')",StudentAccess.hash("switch"),"pack@example.com");
        try{
            memberships.begin("switch",new Memberships.Choice("Essential",99900,true));
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                ()->memberships.pause("switch","sub_test","pause"));
            jdbc.update("UPDATE recurring SET state='active'");
            memberships.pause("switch","sub_test","pause");
            assertEquals("paused",jdbc.queryForObject("SELECT state FROM recurring",String.class));
            memberships.pause("switch","sub_test","resume");
            memberships.change("switch","sub_test",new Memberships.Choice("Essential",275700,true,3));
            assertEquals("cancelled",jdbc.queryForObject("SELECT state FROM recurring",String.class));
            assertEquals(3,jdbc.queryForObject("SELECT months FROM plan_choice WHERE email='pack@example.com'",Integer.class));
        }finally{
            jdbc.update("DELETE FROM invoice WHERE payment_id='pay_pack'");
            jdbc.update("DELETE FROM plan_choice WHERE email='pack@example.com'");
            jdbc.update("DELETE FROM student_session WHERE email='pack@example.com'");
        }
    }

    @Test @org.springframework.transaction.annotation.Transactional
    void bioPromotionUsesPublishedProductPrice(){
        jdbc.update("UPDATE product SET price=169900 WHERE slug='move-with-ease'");
        var growth=new StudioGrowth(jdbc);
        var today=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        growth.offer(new StudioGrowth.Offer("SUN20",20,today,today));
        growth.save(new StudioGrowth.Promotion("morning_flow","Sunrise","","move-with-ease","SUN20",today,today,true));
        var card=growth.published().stream().filter(r->"morning_flow".equals(r.get("tag"))).findFirst().orElseThrow();
        var quote=new PaymentController.Quote((String)card.get("destination"),(String)card.get("coupon"),1);
        assertEquals(135920,ledger.quote(quote).get("amount"));
        growth.remove("SUN20");
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->ledger.quote(quote));
    }

    @Test @org.springframework.transaction.annotation.Transactional
    void couponHonoursBothEndsOfIndiaWindow(){
        jdbc.update("""
          INSERT INTO studio_offer(code,percent,starts,ends)
          SELECT 'EARLY',10,t+1,t+2 FROM (SELECT (now() AT TIME ZONE 'Asia/Kolkata')::date t) window_date
          """);
        var pack=new PaymentController.Quote("personal-coaching","EARLY",5);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->ledger.quote(pack));
        jdbc.update("UPDATE studio_offer SET starts=starts-1, ends=ends-2 WHERE code='EARLY'");
        assertEquals(899550,ledger.quote(pack).get("amount"));
        jdbc.update("UPDATE studio_offer SET starts=starts-1, ends=ends-1 WHERE code='EARLY'");
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,()->ledger.quote(pack));
    }

    @Test void quotesAndInvoiceAreServerOwned() throws Exception {
        jdbc.update("INSERT INTO studio_offer VALUES ('FLOW20',20,current_date+1)");
        try{
            String body="""
                {"slug":"mindful-reset","name":"Priya","phone":"+919876543210","email":"priya@example.com","consent":true,"coupon":"FLOW20","expected":63920}
                """;
            assertEquals(409,post("/api/payments/order",body.replace("63920","101"),null).statusCode());
            assertEquals(201,post("/api/payments/order",body,null).statusCode());
            assertEquals(63920,jdbc.queryForObject("SELECT amount FROM payment_order",Integer.class));
            ledger.markPaid("order_TEST1","pay_invoice",63920);
            ledger.markPaid("order_TEST1","pay_invoice",63920);
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM invoice WHERE payment_id='pay_invoice' AND amount=63920",Integer.class));
        }finally{
            jdbc.update("DELETE FROM invoice WHERE payment_id='pay_invoice'");
            jdbc.update("DELETE FROM studio_offer WHERE code='FLOW20'");
        }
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
                + "{\"id\":\"pay_TEST1\",\"order_id\":\"order_TEST1\",\"amount\":79900,\"currency\":\"INR\",\"status\":\"captured\"}}}}";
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

    @Test void missedCaptureAndDuplicateRefund() throws Exception {
        order();
        paymentStatus="authorized";
        review.refresh("order_TEST1");
        assertEquals("pending",status());
        paymentStatus="captured";
        review.refresh("order_TEST1");
        assertEquals("paid",status());
        var request=new PaymentReview.Refund(10000,0,"Schedule change",java.util.UUID.randomUUID());
        review.submit("order_TEST1",request);
        assertEquals(10000,jdbc.queryForObject("SELECT refunded FROM purchase_summary",Integer.class));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->review.submit("order_TEST1",request));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->review.submit("order_TEST1",new PaymentReview.Refund(70000,10000,"Too much",java.util.UUID.randomUUID())));
        assertEquals(1,sent.get());
        var row=ledger.orders().getFirst();
        assertEquals("partial",row.get("status"));
        assertEquals(false,row.get("checkFailed"));
        assertEquals("processed",row.get("refundState"));
        assertEquals("processed",jdbc.queryForObject("SELECT state FROM refund_request",String.class));
    }

    @Test void uncertainSubmissionBlocksUntilProviderConfirms() throws Exception {
        order();
        timeout=true;
        var request=new PaymentReview.Refund(10000,0,"Test",java.util.UUID.randomUUID());
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->review.submit("order_TEST1",request));
        assertEquals("unknown",jdbc.queryForObject("SELECT state FROM refund_request",String.class));
        String saved=refundList;
        refundList="";
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->review.submit("order_TEST1",new PaymentReview.Refund(10000,0,"Retry",java.util.UUID.randomUUID())));
        assertEquals(1,sent.get());
        refundList=saved;
        review.refresh("order_TEST1");
        assertEquals("processed",jdbc.queryForObject("SELECT state FROM refund_request",String.class));
        assertEquals(1,sent.get());
    }

    @Test void refundAndReconciliationRequireAdmin() throws Exception {
        order();
        String request="""
            {"amount":10000,"expectedRefunded":0,"reason":"Test","requestId":"2b96c129-8fa8-4c23-b263-efe06978c8ec"}
            """;
        String path="/api/admin/orders/order_TEST1/";
        assertEquals(401,post(path+"refund",request,null).statusCode());
        assertEquals(401,post(path+"check","{}",null).statusCode());
        assertEquals(0,sent.get());
        assertEquals("pending",status());
    }

    @Test void concurrentRefundsReserveOneBalance() throws Exception {
        order();
        review.refresh("order_TEST1");
        var start=new java.util.concurrent.CyclicBarrier(2);
        java.util.concurrent.Callable<Integer> run=()->{
            start.await(5,java.util.concurrent.TimeUnit.SECONDS);
            try {
                review.submit("order_TEST1",new PaymentReview.Refund(10000,0,"Class cancellation",java.util.UUID.randomUUID()));
                return 204;
            } catch(org.springframework.web.server.ResponseStatusException ex) {
                return ex.getStatusCode().value();
            }
        };
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first=pool.submit(run);
            var second=pool.submit(run);
            assertEquals(java.util.Set.of(204,409),java.util.Set.of(first.get(),second.get()));
        }
        assertEquals(1,sent.get());
        assertEquals(10000,jdbc.queryForObject("SELECT refunded FROM purchase_summary",Integer.class));
    }

    @Test void quarterlyAndAnnualMandatesUseMatchingPlanAndTotal(){
        String email="cycles@example.com";
        jdbc.update("insert into student_session values (?,?,now()+interval '1 hour')",StudentAccess.hash("cycles"),email);
        try{
            for(int months:new int[]{3,12}){
                int amount=months==3?275700:995000;
                org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    ()->memberships.begin("cycles",new Memberships.Choice("Essential",amount-1,true,months)));
                memberships.begin("cycles",new Memberships.Choice("Essential",amount,true,months));
                assertEquals(months,jdbc.queryForObject("SELECT months FROM recurring WHERE email=?",Integer.class,email));
                jdbc.update("DELETE FROM recurring WHERE email=?",email);
            }
        }finally{jdbc.update("DELETE FROM student_session WHERE email=?",email);}
    }

    @Test void recurringAccessRequiresVerifiedCaptureAndSurvivesCancellationUntilEnd() throws Exception {
        String email="recurring@example.com";
        jdbc.update("insert into student_session values (?,?,now()+interval '1 hour')",StudentAccess.hash("paid-user"),email);
        var choice=new Memberships.Choice("Essential",99900,true);
        memberships.begin("paid-user",choice);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
            ()->memberships.begin("paid-user",choice));
        String query="SELECT count(*) FROM current_members WHERE email=?";
        assertEquals(0,jdbc.queryForObject(query,Integer.class,email));
        String body="""
            {"event":"subscription.charged","created_at":123,"payload":{
            "subscription":{"entity":{"id":"sub_test","status":"active","plan_id":"plan_demo","current_end":%d}},
            "payment":{"entity":{"id":"pay_rec","status":"captured","amount":99900,"currency":"INR"}}}}
            """.formatted(java.time.Instant.now().plusSeconds(80000).getEpochSecond());
        assertEquals(400,post("/api/payments/webhook",body,"forged").statusCode());
        for(int i=0;i<2;i++) assertEquals(200,post("/api/payments/webhook",body,
            Razorpay.sign("fake-webhook-secret",body.getBytes(StandardCharsets.UTF_8))).statusCode());
        memberships.cancel("paid-user","sub_test");
        assertEquals(1,jdbc.queryForObject(query,Integer.class,email));
        jdbc.update("UPDATE renewal SET paid_until=now()-interval '1 hour'");
        assertEquals(0,jdbc.queryForObject(query,Integer.class,email));
    }
}
