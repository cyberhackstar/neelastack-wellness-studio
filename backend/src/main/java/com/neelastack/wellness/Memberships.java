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
    private final StudioProfile profile;
    private final Razorpay provider;
    private final StudentAccess access;
    private final JdbcTemplate db;
    private final Map<String,String> plans;
    private final org.springframework.core.env.Environment env;
    private final Map<String,Integer> prices=Map.of("Essential",99900,"Signature",199900,"Private",499900);
    Memberships(StudioProfile profile,Razorpay provider,StudentAccess access,JdbcTemplate db,
        @Value("${PLAN_ESSENTIAL:}") String essential,@Value("${PLAN_SIGNATURE:}") String signature,
        @Value("${PLAN_PRIVATE:}") String personal,org.springframework.core.env.Environment env) {
        this.env=env;this.profile=profile;
        this.provider=provider;
        this.access=access;
        this.db=db;
        plans=Map.of("Essential",essential,"Signature",signature,"Private",personal);
    }

    private String planId(String name,int months){
        if(months==1)return plans.getOrDefault(name,"");
        return env.getProperty("PLAN_"+name.toUpperCase(Locale.ROOT)+(months==3?"_QUARTERLY":"_ANNUAL"),"");
    }
    private int rate(String name,int months,Map<String,String> settings){
        long rupees=Long.parseLong(settings.getOrDefault("monthly_"+name,String.valueOf(prices.get(name)/100)));
        return (int)((rupees*months*(months==3?92:months==12?83:100)+50)/100)*100;
    }
    @GetMapping("/options")
    List<Map<String,Object>> options(){
        var settings=profile.read().fields();
        List<Map<String,Object>> offerings=new ArrayList<>();
        for(int months:List.of(1,3,12)) for(String name:List.of("Essential","Signature","Private")){
            if(provider.enabled() && planId(name,months).matches("plan_[A-Za-z0-9]+"))
                offerings.add(Map.of("plan",name,"amount",rate(name,months,settings),"months",months));
        }
        return offerings;
    }
    Map<String,Object> info(String email) {
        return Map.of("stopped",db.queryForObject("SELECT EXISTS(SELECT 1 FROM followup_stop WHERE email=?)",Boolean.class,email),
            "credits",db.queryForObject("SELECT count(*) FROM free_units WHERE email=?",Integer.class,email),
            "frozen",db.queryForList("SELECT plan,frozen_on::text AS since FROM studio_pass WHERE email=? AND frozen_on IS NOT NULL",email),
            "next",db.queryForList("SELECT plan,months,amount FROM plan_choice WHERE email=?",email),
            "options",options(),"contracts",db.queryForList("""
            SELECT id,plan,months,state,ending,amount,CASE WHEN state='created' THEN checkout END AS checkout
            FROM recurring WHERE email=? AND state NOT IN ('completed','expired','cancelled')
            """,email),"charges",db.queryForList("""
            SELECT r.payment_id,c.plan,r.amount,r.paid_until, r.recorded,
                (SELECT coalesce(sum(amount),0) FROM settled_refund f WHERE f.payment_id=r.payment_id) AS refunded
            FROM recurring c JOIN renewal r ON c.id=r.contract WHERE c.email=? ORDER BY r.recorded DESC
            """,email));
    }

    record Choice(String plan, int amount,boolean consent,Integer months) {
        Choice(String plan,int amount,boolean consent){this(plan,amount,consent,1);}
    }
    @PostMapping
    @ResponseStatus(NO_CONTENT)
    @Transactional
    void begin(@RequestHeader("X-Student") String key,@RequestBody Choice choice) {
        String email=access.student(key);
        int months=choice.months()==null?1:choice.months();
        if(!List.of(1,3,12).contains(months) || choice.plan()==null || !prices.containsKey(choice.plan()) || !choice.consent() || !provider.enabled() ||
                !planId(choice.plan(),months).matches("plan_[a-zA-Z0-9]+") ||
                rate(choice.plan(),months,profile.read().fields())!=choice.amount()) throw new ResponseStatusException(BAD_REQUEST);
        db.queryForList("SELECT pg_advisory_xact_lock(hashtext(?))",email);
        if(db.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM recurring WHERE email=? AND state NOT IN ('completed','expired','cancelled'))
                OR EXISTS(SELECT 1 FROM current_members WHERE email=?) OR EXISTS(SELECT 1 FROM studio_pass WHERE email=? AND frozen_on IS NOT NULL)
            """,Boolean.class,email,email,email)) throw new ResponseStatusException(CONFLICT);
        String plan=planId(choice.plan(),months);
        JsonNode details=provider.plan(plan);
        String period=details.path("period").asString("");
        int interval=details.path("interval").asInt(0);
        if(!((period.equals("monthly") && interval==months) || (period.equals("quarterly") && months==3 && interval==1)
           || (period.equals("yearly") && months==12 && interval==1)) ||
           !"INR".equals(details.path("item").path("currency").asString("")) ||
           details.path("item").path("amount").asInt(0)!=choice.amount()) throw new ResponseStatusException(CONFLICT);
        JsonNode result=provider.subscribe(plan,Math.max(2,12/months));
        String id=result.path("id").asString("");
        String url=result.path("short_url").asString("");
        if(!id.matches("sub_[a-zA-Z0-9]{1,50}") || !plan.equals(result.path("plan_id").asString("")) ||
           !url.matches("https://(rzp[.]io|rzp[.]to|razorpay[.]com)/[A-Za-z0-9/_-]+")) throw new ResponseStatusException(BAD_GATEWAY);
        db.update("INSERT INTO recurring(id,email,plan,provider_plan,amount,checkout,months) VALUES (?,?,?,?,?,?,?)",
            id,email,choice.plan(),plan,choice.amount(),url,months);
        db.update("DELETE FROM plan_choice WHERE email=?",email);
    }

    @PostMapping("/{id}/switch")
    @ResponseStatus(NO_CONTENT)
    @Transactional
    void change(@RequestHeader("X-Student") String key,@PathVariable String id,@RequestBody Choice choice){
        String email=access.student(key);
        if(!choice.consent() || choice.months()==null || options().stream().noneMatch(o->
          o.get("plan").equals(choice.plan()) && o.get("months").equals(choice.months()) && o.get("amount").equals(choice.amount())))
            throw new ResponseStatusException(BAD_REQUEST);
        db.queryForList("SELECT pg_advisory_xact_lock(hashtext(?))",email);
        if(db.queryForList("""
          SELECT id FROM recurring WHERE email=? AND id=? AND state IN ('active','paused')
          AND (plan<>? OR months<>?) FOR UPDATE
          """,email,id,choice.plan(),choice.months()).isEmpty())throw new ResponseStatusException(CONFLICT);
        db.update("""
          INSERT INTO plan_choice VALUES(?,?,?,?) ON CONFLICT(email) DO UPDATE
          SET plan=excluded.plan,months=excluded.months,amount=excluded.amount
          """,email,choice.plan(),choice.months(),choice.amount());
        cancel(key,id);
    }

    @PostMapping("/{id}/{operation:pause|resume}")
    @ResponseStatus(NO_CONTENT)
    @Transactional
    void pause(@RequestHeader("X-Student") String key,@PathVariable String id,@PathVariable String operation){
        String email=access.student(key);
        boolean pausing=operation.equals("pause");
        String before=pausing?"active":"paused",after=pausing?"paused":"active";
        var contracts=db.queryForList("""
            SELECT provider_plan FROM recurring WHERE id=? AND email=? AND state=? AND NOT ending FOR UPDATE
            """,String.class,id,email,before);
        if(contracts.isEmpty() || !provider.enabled())throw new ResponseStatusException(CONFLICT);
        JsonNode current=provider.subscription(id);
        if(!id.equals(current.path("id").asString("")) || !contracts.getFirst().equals(current.path("plan_id").asString("")))
            throw new ResponseStatusException(BAD_GATEWAY);
        String state=current.path("status").asString("");
        if(before.equals(state)){
            var result=provider.pauseOrResume(id,pausing);
            if(!id.equals(result.path("id").asString("")) || !after.equals(result.path("status").asString("")) ||
               !contracts.getFirst().equals(result.path("plan_id").asString(""))) throw new ResponseStatusException(BAD_GATEWAY);
        }else if(!after.equals(state))throw new ResponseStatusException(CONFLICT);
        db.update("UPDATE recurring SET state=?,event_time=greatest(event_time,?) WHERE id=?",after,java.time.Instant.now().getEpochSecond(),id);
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
