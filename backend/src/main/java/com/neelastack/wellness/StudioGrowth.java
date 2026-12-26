package com.neelastack.wellness;

import java.util.*;
import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
class StudioGrowth {
    @org.springframework.beans.factory.annotation.Autowired private StudioLicence licence;
    private final JdbcTemplate db;
    StudioGrowth(JdbcTemplate db){this.db=db;}
    record Visit(String source,String campaign){}
    static String tag(String value){
        return value!=null && value.matches("[a-zA-Z0-9_-]{1,48}")?value.toLowerCase(Locale.ROOT):"direct";
    }
    @PostMapping("/api/visit")
    @ResponseStatus(NO_CONTENT)
    void visit(@RequestBody Visit v){
        db.update("""
            INSERT INTO visit(source,campaign) VALUES(?,?)
            ON CONFLICT(day,source,campaign) DO UPDATE SET hits=visit.hits+1
            """,tag(v.source()),tag(v.campaign()));
    }
    record Offer(String code,int percent,LocalDate ends,LocalDate starts){}
    @PostMapping("/api/admin/offer")
    @ResponseStatus(NO_CONTENT)
    void offer(@RequestBody Offer o){
        if(o.code()==null || !o.code().matches("[A-Z0-9]{3,20}") || o.percent()<1 || o.percent()>80 || o.ends()==null || (o.starts()!=null && o.starts().isAfter(o.ends())))
            throw new ResponseStatusException(BAD_REQUEST);
        db.update("INSERT INTO studio_offer(code,percent,ends,starts) VALUES(?,?,?,?) ON CONFLICT(code) DO UPDATE SET percent=excluded.percent,ends=excluded.ends,starts=excluded.starts",
            o.code(),o.percent(),o.ends(),o.starts());
    }
    @DeleteMapping("/api/admin/offer/{code}")
    @ResponseStatus(NO_CONTENT)
    void remove(@PathVariable String code){db.update("DELETE FROM studio_offer WHERE code=?",code);}
    record Promotion(String tag,String headline,String caption,String destination,String coupon,LocalDate starts,LocalDate ends,boolean published){}
    @PutMapping("/api/admin/promotions")
    @ResponseStatus(NO_CONTENT)
    void save(@RequestBody Promotion p){
        if(p.tag()==null || !p.tag().matches("[a-z0-9_-]{2,48}") || p.tag().equals("direct") ||
           p.headline()==null || p.headline().isBlank() || p.headline().length()>70 ||
           p.caption()==null || p.caption().length()>180 || p.starts()==null || p.ends()==null || p.ends().isBefore(p.starts()) ||
           p.destination()==null || !(p.destination().equals("challenge") || Boolean.TRUE.equals(db.queryForObject(
              "SELECT EXISTS(SELECT FROM product WHERE slug=?)",Boolean.class,p.destination()))))
            throw new ResponseStatusException(BAD_REQUEST);
        if(p.coupon()!=null && (p.destination().equals("challenge") || !Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS(SELECT FROM studio_offer WHERE code=? AND (starts IS NULL OR starts<=?) AND ends>=?)",
            Boolean.class,p.coupon(),p.starts(),p.ends()))))throw new ResponseStatusException(BAD_REQUEST);
        db.update("""
            INSERT INTO promotion(tag,headline,caption,destination,coupon,starts,ends,published) VALUES(?,?,?,?,?,?,?,?)
            ON CONFLICT(tag) DO UPDATE SET headline=excluded.headline,caption=excluded.caption,destination=excluded.destination,
             coupon=excluded.coupon,starts=excluded.starts,ends=excluded.ends,published=excluded.published
            """,p.tag(),p.headline().strip(),p.caption().strip(),p.destination(),p.coupon(),p.starts(),p.ends(),p.published());
    }
    @GetMapping("/api/promotions")
    List<Map<String,Object>> published(){
        if(!licence.enabled("promotions"))return List.of();
        return db.queryForList("SELECT tag,headline,caption,destination,coupon,percent,ends::text FROM live_promotion ORDER BY starts DESC,tag");
    }
    @PutMapping("/api/admin/reward-target/{target}")
    @ResponseStatus(NO_CONTENT)
    void target(@PathVariable int target){
        if(target<1||target>20)throw new ResponseStatusException(BAD_REQUEST);
        db.update("UPDATE studio_automation SET reward_target=?",target);
    }
    @GetMapping("/api/admin/growth")
    Map<String,Object> growth(){
        return Map.of("promotions",db.queryForList("""
            SELECT p.tag,p.headline,p.caption,p.destination,p.coupon,p.starts::text,p.ends::text,p.published,
            l.tag IS NOT NULL AS live FROM promotion p LEFT JOIN live_promotion l USING(tag) ORDER BY p.starts DESC,p.tag
            """),
        "target",db.queryForObject("SELECT reward_target FROM studio_automation",Integer.class),
        "earned",db.queryForObject("SELECT count(*) FROM referrals WHERE conversions>=(SELECT reward_target FROM studio_automation)",Integer.class),
        "offers",db.queryForList("SELECT code,percent,starts::text,ends::text,(SELECT count(*) FROM payment_order o JOIN purchase_summary s USING(order_id) WHERE o.coupon=code AND s.display_status IN ('paid','partial')) AS uses FROM studio_offer ORDER BY ends DESC"),
        "campaigns",db.queryForList("""
          WITH traffic AS (SELECT source,campaign,sum(hits) AS hits FROM visit WHERE day>=current_date-29 GROUP BY 1,2),
          leads AS (SELECT coalesce(source,'direct') source,coalesce(campaign,'direct') campaign,
            count(*) AS registrations FROM registration WHERE created_at>=current_date-29 GROUP BY 1,2),
          sales AS (SELECT coalesce(o.source,'direct') source,coalesce(o.campaign,'direct') campaign,
          count(*) AS orders,count(*) FILTER(WHERE s.display_status IN ('paid','partial')) AS paid,
          sum(CASE WHEN o.status='paid' THEN greatest(0,o.amount-s.refunded) ELSE 0 END) AS net
          FROM payment_order o JOIN purchase_summary s USING(order_id) WHERE o.created_at>=current_date-29 GROUP BY 1,2)
          SELECT source,campaign,coalesce(hits,0) hits,coalesce(registrations,0) registrations,coalesce(orders,0) orders,coalesce(paid,0) paid,coalesce(net,0) net
          FROM traffic FULL JOIN leads USING(source,campaign) FULL JOIN sales USING(source,campaign) ORDER BY net DESC LIMIT 100
          """));
    }
}