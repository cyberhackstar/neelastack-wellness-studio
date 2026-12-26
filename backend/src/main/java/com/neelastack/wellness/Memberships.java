package com.neelastack.wellness;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/student/membership")
class Memberships {
    private final Razorpay provider;
    private final StudentAccess access;
    private final JdbcTemplate db;
    private final Map<String,String> plans;
    private final Map<String,Integer> prices=Map.of("Essential",99900,"Signature",199900,"Private",499900);
    Memberships(Razorpay provider,StudentAccess access,JdbcTemplate db,
        @Value("${PLAN_ESSENTIAL:}") String essential,@Value("${PLAN_SIGNATURE:}") String signature,
        @Value("${PLAN_PRIVATE:}") String personal) {
        this.provider=provider;
        this.access=access;
        this.db=db;
        plans=Map.of("Essential",essential,"Signature",signature,"Private",personal);
    }

    Map<String,Object> info(String email) {
        var offerings=prices.entrySet().stream().filter(e->provider.enabled() && plans.get(e.getKey()).matches("plan_[A-Za-z0-9]+"))
            .sorted(Map.Entry.comparingByValue()).map(e->Map.of("plan",e.getKey(),"amount",e.getValue())).toList();
        return Map.of("options",offerings,"contracts",db.queryForList("""
            SELECT id,plan,state,ending,amount,CASE WHEN state='created' THEN checkout END AS checkout
            FROM recurring WHERE email=? AND state NOT IN ('completed','expired','cancelled')
            """,email),"charges",db.queryForList("""
            SELECT r.payment_id,c.plan,r.amount,r.paid_until, r.recorded,
                (SELECT coalesce(sum(amount),0) FROM settled_refund f WHERE f.payment_id=r.payment_id) AS refunded
            FROM recurring c JOIN renewal r ON c.id=r.contract WHERE c.email=? ORDER BY r.recorded DESC
            """,email));
    }

    record Choice(String plan, int amount,boolean consent) {}
    @PostMapping
    @ResponseStatus(NO_CONTENT)
    @Transactional
    void begin(@RequestHeader("X-Student") String key,@RequestBody Choice choice) {
        String email=access.student(key);
        if(choice.plan()==null || !choice.consent() || !provider.enabled() ||
                !plans.getOrDefault(choice.plan(),"").matches("plan_[a-zA-Z0-9]+") ||
                prices.get(choice.plan())!=choice.amount()) throw new ResponseStatusException(BAD_REQUEST);
        db.queryForList("SELECT pg_advisory_xact_lock(hashtext(?))",email);
        if(db.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM recurring WHERE email=? AND state NOT IN ('completed','expired','cancelled'))
                OR EXISTS(SELECT 1 FROM current_members WHERE email=?)
            """,Boolean.class,email,email)) throw new ResponseStatusException(CONFLICT);
        String plan=plans.get(choice.plan());
        JsonNode details=provider.plan(plan);
        if(!"monthly".equals(details.path("period").asString("")) || details.path("interval").asInt(0)!=1 ||
           !"INR".equals(details.path("item").path("currency").asString("")) ||
           details.path("item").path("amount").asInt(0)!=choice.amount()) throw new ResponseStatusException(CONFLICT);
        JsonNode result=provider.subscribe(plan);
        String id=result.path("id").asString("");
        String url=result.path("short_url").asString("");
        if(!id.matches("sub_[a-zA-Z0-9]{1,50}") || !plan.equals(result.path("plan_id").asString("")) ||
           !url.matches("https://(rzp[.]io|rzp[.]to|razorpay[.]com)/[A-Za-z0-9/_-]+")) throw new ResponseStatusException(BAD_GATEWAY);
        db.update("INSERT INTO recurring(id,email,plan,provider_plan,amount,checkout) VALUES (?,?,?,?,?,?)",
            id,email,choice.plan(),plan,choice.amount(),url);
    }

    @PostMapping("/{id}/cancel")
    @ResponseStatus(NO_CONTENT)
    @Transactional
    void cancel(@RequestHeader("X-Student") String key,@PathVariable String id) {
        String email=access.student(key);
        var rows=db.queryForList("""
            SELECT state FROM recurring WHERE id=? AND email=? AND NOT ending
            AND state NOT IN ('completed','expired','cancelled') FOR UPDATE
            """,String.class,id,email);
        if(rows.isEmpty()) throw new ResponseStatusException(CONFLICT);
        // Stop future debits immediately. Existing paid periods are tracked separately.
        var result=provider.cancelSubscription(id,false);
        if(!id.equals(result.path("id").asString("")) || !"cancelled".equals(result.path("status").asString("")))
            throw new ResponseStatusException(BAD_GATEWAY);
        db.update("UPDATE recurring SET state='cancelled', ending=true WHERE id=?",id);
    }

    @Transactional
    void receive(JsonNode event) {
        var payload=event.path("payload");
        var contract=payload.path("subscription").path("entity");
        String id=contract.path("id").asString("");
        var rows=db.queryForList("SELECT provider_plan,amount FROM recurring WHERE id=? FOR UPDATE",id);
        if(rows.isEmpty()) return;
        if(!rows.getFirst().get("provider_plan").equals(contract.path("plan_id").asString("")))
            throw new ResponseStatusException(BAD_REQUEST);
        String state=contract.path("status").asString("");
        long timestamp=event.path("created_at").asLong(0);
        if("subscription.charged".equals(event.path("event").asString(""))) {
            var pay=payload.path("payment").path("entity");
            String payment=pay.path("id").asString("");
            int amount=pay.path("amount").asInt(0);
            long end=contract.path("current_end").asLong(0);
            if(!payment.matches("pay_[a-zA-Z0-9]{1,30}") || !"captured".equals(pay.path("status").asString("")) ||
                !"INR".equals(pay.path("currency").asString("")) || !rows.getFirst().get("amount").equals(amount) ||
                end<=0) throw new ResponseStatusException(BAD_REQUEST);
            db.update("INSERT INTO renewal(payment_id,contract,amount,paid_until) VALUES (?,?,?,to_timestamp(?)) ON CONFLICT DO NOTHING",
                    payment,id,amount,end);
        }
        if(!state.isBlank()) db.update("""
            UPDATE recurring SET state=?,event_time=? WHERE id=? AND event_time<=?
              AND state NOT IN ('cancelled','expired','completed')
            """,state,timestamp,id,timestamp);
    }
}
