package com.neelastack.wellness;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
class StudioAutomation {
    @org.springframework.beans.factory.annotation.Autowired private StudioLicence licence;
    private final String site;
    private final JdbcTemplate db;
    private final StudentAccess access;
    private final Razorpay gateway;
    private final PaymentReview review;
    private final StudioProfile profile;
    StudioAutomation(@Value("${PUBLIC_SITE_URL:}") String site,JdbcTemplate db,StudentAccess access,
                     Razorpay gateway,PaymentReview review,StudioProfile profile){
        this.site=site;this.db=db;this.access=access;this.gateway=gateway;this.review=review;this.profile=profile;
    }
    record Options(boolean recovery,boolean challenge,boolean interest){}
    @GetMapping("/api/followups")
    Options options(){
        if(!licence.enabled("automation"))return new Options(false,false,false);
        return db.queryForObject("SELECT recovery,challenge,interest FROM studio_automation",
            (rs,n)->new Options(rs.getBoolean(1),rs.getBoolean(2),rs.getBoolean(3)));
    }
    @GetMapping("/api/admin/followups")
    Map<String,Object> status(){
        return Map.of("options",options(),"ready",ready(),"stats",db.queryForMap("""
            SELECT (SELECT count(*) FROM eligible_followups) AS due,
              count(*) FILTER(WHERE state='sent') AS sent,
              count(*) FILTER(WHERE state='uncertain') AS uncertain FROM followup_attempt
            """));
    }
    private boolean ready(){return site.matches("https://[a-zA-Z0-9.-]+") && access.mailReady();}
    @PutMapping("/api/admin/followups")
    @ResponseStatus(NO_CONTENT)
    @org.springframework.transaction.annotation.Transactional
    void configure(@RequestBody Options input){
        if((input.challenge() || input.recovery() || input.interest()) && !ready())throw new ResponseStatusException(CONFLICT);
        db.update("UPDATE studio_automation SET recovery=?,challenge=?,interest=?",input.recovery(),input.challenge(),input.interest());
        if(!input.recovery())db.update("UPDATE payment_order SET followup_at=NULL WHERE followup_at IS NOT NULL");
        if(!input.challenge())db.update("UPDATE registration SET followup_at=NULL WHERE kind='challenge' AND followup_at IS NOT NULL");
        if(!input.interest())db.update("UPDATE registration SET followup_at=NULL WHERE kind='interest' AND followup_at IS NOT NULL");
    }
    @PostMapping("/api/student/stop-followups")
    @ResponseStatus(NO_CONTENT)
    void stop(@RequestHeader("X-Student") String key){
        db.update("INSERT INTO followup_stop(email) VALUES(?) ON CONFLICT DO NOTHING",access.student(key));
    }
    @PostMapping("/api/student/recover/{id}")
    Map<String,Object> recover(@RequestHeader("X-Student") String key,@PathVariable String id){
        String email=access.student(key);
        var rows=db.queryForList("""
            SELECT p.order_id,p.amount,p.label FROM payment_order p WHERE p.order_id=? AND lower(p.email)=? AND p.status='pending'
              AND p.created_at>now()-interval '48 hours'
              AND NOT EXISTS(SELECT 1 FROM payment_order x WHERE lower(x.email)=? AND x.slug=p.slug AND x.order_id<>p.order_id
                 AND ((x.status='paid' AND (x.slug<>'personal-coaching' OR x.paid_at>=p.created_at)) OR x.created_at>p.created_at))
            """,id,email,email);
        if(rows.isEmpty() || !review.retryable(id) ||
          !Boolean.TRUE.equals(db.queryForObject("SELECT status='pending' FROM payment_order WHERE order_id=?",Boolean.class,id)))
            throw new ResponseStatusException(CONFLICT);
        return Map.of("orderId",id,"amount",rows.getFirst().get("amount"),"keyId",gateway.keyId());
    }
    @Scheduled(fixedDelay=300000,initialDelay=120000)
    void deliver(){
        if(!ready() || !licence.enabled("automation"))return;
        for(var row:db.queryForList("SELECT * FROM eligible_followups ORDER BY due LIMIT 20")){
            String kind=(String)row.get("kind"),id=(String)row.get("source_id"),email=(String)row.get("email");
            boolean cart=kind.equals("recovery");
            try{
                if(cart && !review.retryable(id))continue;
                String name=profile.read().fields().getOrDefault("fullName","AĀRA Wellness");
                String title=cart?"Your unfinished checkout":"Your next practice";
                String body=cart?"Your checkout is still pending. Check your order before continuing. If already debited, contact the studio before retrying. "+site+"/student-login/":
                    "Thank you for joining the challenge. Explore classes and membership options at "+site+"/#membership";
                if(kind.equals("interest")){
                    title="Following up on your yoga enquiry";
                    body="Thank you for your interest. Explore the studio programmes and choose a practice here "+site+"/#programmes";
                }
                // Claim once after the provider read. Ambiguous SMTP outcomes require operator review.
                if(db.update("""
                    INSERT INTO followup_attempt(kind,source_id) SELECT kind,source_id FROM eligible_followups
                    WHERE kind=? AND source_id=? AND email=? ON CONFLICT DO NOTHING
                    """,kind,id,email)!=1)continue;
                access.send(email,title,name+"\n\n"+body+"\n\nYou requested this single follow-up. Stop future follow-ups in your student space: "+site+"/student-login/");
                db.update("UPDATE followup_attempt SET state='sent' WHERE kind=? AND source_id=?",kind,id);
            }catch(RuntimeException ignored){ /* Keep the attempt uncertain. Never retry an ambiguous send. */ }
        }
    }
}