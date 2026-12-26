package com.neelastack.wellness;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * One-time programme purchases. An order becomes "paid" only when Razorpay says the money
 * is captured: through a signed checkout result checked against the API, or a signed webhook.
 */
@RestController
public class PaymentController {
    record OrderRequest(
            @NotBlank @Size(max = 60) String slug,
            @NotBlank @Size(max = 80) String name,
            @NotNull @Pattern(regexp = "\\+[1-9][0-9 ]{7,16}") String phone,
            @Email @Size(max = 160) String email,
            String source,String campaign,String coupon,String referrer,Integer expected,Integer units,Boolean followup,
            @AssertTrue boolean consent) {}

    record VerifyRequest(
            @NotBlank @Pattern(regexp = "order_[A-Za-z0-9]{1,30}") String orderId,
            @NotBlank @Pattern(regexp = "pay_[A-Za-z0-9]{1,30}") String paymentId,
            @NotBlank String signature) {}

    @org.springframework.beans.factory.annotation.Autowired private StudioLicence licence;
    private final JdbcClient db;
    private final Razorpay razorpay;
    private final JsonMapper json;
    private final Memberships memberships;
    @org.springframework.beans.factory.annotation.Value("${REFUNDS_ENABLED:false}")
    private boolean refundsEnabled;

    PaymentController(JdbcClient db, Razorpay razorpay, JsonMapper json, Memberships memberships) {
        this.memberships=memberships;
        this.db = db;
        this.razorpay = razorpay;
        this.json = json;
    }

    /** Programmes that can be bought online. Empty while payments are off. */
    @GetMapping("/api/products")
    List<Map<String, Object>> products() {
        return razorpay.enabled() ? db.sql("SELECT slug, name, price FROM product ORDER BY slug").query().listOfRows() : List.of();
    }

    record Quote(String slug,String coupon,Integer units){}
    static int count(String slug,Integer requested) {
        int n=requested==null?1:requested;
        if(n!=1 && (!"personal-coaching".equals(slug) || !List.of(5,10,20).contains(n)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return n;
    }
    @PostMapping("/api/payments/quote")
    Map<String,Integer> quote(@RequestBody Quote q){
        requireEnabled();
        int price=db.sql("SELECT price FROM product WHERE slug=?").param(q.slug()).query(Integer.class).optional()
            .orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST));
        long subtotal=(long)price*count(q.slug(),q.units());
        if(subtotal>Integer.MAX_VALUE)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        price=(int)subtotal;
        if(q.coupon()!=null && !q.coupon().isBlank()){
            int discount=db.sql("SELECT percent FROM studio_offer WHERE code=? AND (starts IS NULL OR starts<=(now() AT TIME ZONE 'Asia/Kolkata')::date) AND ends>=(now() AT TIME ZONE 'Asia/Kolkata')::date")
                .param(q.coupon()).query(Integer.class).optional().orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST));
            price=(int)((long)price*(100-discount)/100);
        }
        return Map.of("amount",price);
    }

    @PostMapping("/api/payments/order")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> order(@Valid @RequestBody OrderRequest r) {
        requireEnabled();
        int price=quote(new Quote(r.slug(),r.coupon(),r.units())).get("amount");
        if((r.expected()!=null && r.expected()!=price) || (r.coupon()!=null && !r.coupon().isBlank() && r.expected()==null))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        int units=count(r.slug(),r.units());
        if("personal-coaching".equals(r.slug()) && (r.email()==null || r.email().isBlank() || r.expected()==null))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String orderId = razorpay.createOrder(price);
        if (!orderId.matches("order_[a-zA-Z0-9]{1,30}")) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
        String email = r.email() == null || r.email().isBlank() ? null : r.email().strip();
        db.sql("INSERT INTO payment_order (order_id, slug, amount, name, phone,email,source,campaign,coupon,units,label,referrer,followup_at) VALUES (?,?,?,?,?,?,?,?,?,?,(SELECT name || ? FROM product WHERE slug=?),(SELECT code FROM referral WHERE code=? AND email<>lower(?) AND EXISTS(SELECT 1 FROM studio_profile WHERE settings->>'rewards'='yes')),CASE WHEN ? AND (SELECT recovery FROM studio_automation) THEN now()+interval '2 hours' END)")
                .params(orderId, r.slug(), price, r.name().strip(), r.phone().replace(" ", ""),email,StudioGrowth.tag(r.source()),StudioGrowth.tag(r.campaign()),r.coupon(),units,units==1?"":" × "+units,r.slug(),r.referrer(),email,email!=null && Boolean.TRUE.equals(r.followup()) && licence.enabled("automation"))
                .update();
        return Map.of("keyId", razorpay.keyId(), "orderId", orderId, "amount", price);
    }

    @PostMapping("/api/payments/verify")
    Map<String, String> verify(@Valid @RequestBody VerifyRequest r) {
        requireEnabled();
        int amount = db.sql("SELECT amount FROM payment_order WHERE order_id = ?").param(r.orderId())
                .query(Integer.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!razorpay.signedByCheckout(r.orderId(), r.paymentId(), r.signature())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad_signature");
        }
        JsonNode payment = razorpay.payment(r.paymentId());
        boolean captured = captured(payment,r.orderId(),r.paymentId(),amount);
        if (captured) {
            markPaid(r.orderId(), r.paymentId(), amount);
        }
        // "pending": the webhook completes it once the money is captured.
        return Map.of("status", captured ? "paid" : "pending");
    }

    @PostMapping("/api/payments/webhook")
    void webhook(@RequestBody byte[] body, @RequestHeader(name = "X-Razorpay-Signature", required = false) String signature) {
        requireEnabled();
        if (!razorpay.signedByWebhook(body, signature)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "bad_signature");
        }
        JsonNode event = json.readTree(body);
        String type = event.path("event").asString("");
        if (type.startsWith("subscription.")) memberships.receive(event);
        if (List.of("refund.processed","refund.failed","refund.created").contains(type)) {
            recordRefund(event.path("payload").path("refund").path("entity"));
        }
        if (type.equals("payment.captured") || type.equals("order.paid")) {
            JsonNode p=event.path("payload").path("payment").path("entity");
            String order=p.path("order_id").asString("");
            String id=p.path("id").asString("");
            int amount=p.path("amount").asInt(0);
            if (!captured(p,order,id,amount)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            markPaid(order,id,amount);
        }
    }

    static boolean captured(JsonNode p,String order,String id,int amount) {
        return order.matches("order_[a-zA-Z0-9]{1,30}") && id.matches("pay_[a-zA-Z0-9]{1,30}")
            && id.equals(p.path("id").asString("")) && order.equals(p.path("order_id").asString(""))
            && "captured".equals(p.path("status").asString(""))
            && "INR".equals(p.path("currency").asString(""))
            && amount>0 && p.path("amount").asInt(0)==amount;
    }

    void recordRefund(JsonNode refund) {
        String id=refund.path("id").asString("");
        String payment=refund.path("payment_id").asString("");
        String receipt=refund.path("receipt").asString("");
        int amount=refund.path("amount").asInt(0);
        String state=refund.path("status").asString("");
        if (!id.matches("rfnd_[a-zA-Z0-9]{1,50}") || !payment.matches("pay_[a-zA-Z0-9]{1,30}") ||
                amount<=0 || !List.of("processed","pending","failed").contains(state) ||
                !"INR".equals(refund.path("currency").asString(""))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"invalid_refund");
        }
        // Settle before unlocking the next refund. A late pending event cannot undo settlement.
        if (state.equals("processed")) {
            db.sql("INSERT INTO settled_refund(refund_id,payment_id,amount) VALUES (?,?,?) ON CONFLICT DO NOTHING")
                .params(id,payment,amount).update();
        }
        db.sql("""
            UPDATE refund_request SET refund_id=?,state=?
            WHERE payment_id=? AND amount=? AND (refund_id=? OR (refund_id IS NULL AND receipt=?))
              AND (state IN ('unknown','pending') OR ?='processed')
            """).params(id,state,payment,amount,id,receipt,state).update();
    }

    @GetMapping("/api/admin/orders")
    List<Map<String, Object>> orders() {
        return db.sql("""
                SELECT p.order_id AS "orderId", p.payment_id AS "paymentId", p.slug, p.amount, p.refunded,
                       p.name, p.phone, p.display_status AS status, p.created_at AS "createdAt",
                       checks.checked_at AS "checkedAt", checks.check_failed AS "checkFailed", ? AS "canRefund",
                       f.state AS "refundState", f.amount AS "requestAmount", f.receipt, f.refund_id AS "refundId"
                FROM purchase_summary p JOIN payment_order checks ON checks.order_id=p.order_id
                LEFT JOIN LATERAL (
                  SELECT * FROM refund_request WHERE order_id=p.order_id ORDER BY created_at DESC LIMIT 1
                ) f ON true ORDER BY p.created_at DESC""").param(refundsEnabled && razorpay.enabled()).query().listOfRows();
    }

    void markPaid(String orderId, String paymentId, int amount) {
        db.sql("""
                WITH captured AS (
                    UPDATE payment_order SET status = 'paid', payment_id = ?, paid_at = now()
                    WHERE order_id = ? AND amount = ? AND status = 'pending'
                    RETURNING email,order_id,slug,payment_id,amount
                )
                INSERT INTO studio_mail(email,subject,message)
                SELECT email,'Payment recorded','Receipt ' || order_id || ' · ' || slug || ' · INR ' || (amount/100.0)::numeric(12,2) || ' · ' || payment_id ||
                  '. Sign in with this address to check purchase status and published lessons.'
                FROM captured WHERE email IS NOT NULL AND
                  (SELECT coalesce(sum(amount),0) FROM settled_refund s WHERE s.payment_id=captured.payment_id)<captured.amount""")
                .params(paymentId, orderId, amount)
                .update();
    }

    private void requireEnabled() {
        if (!razorpay.enabled()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "payments_off");
        }
    }
}
