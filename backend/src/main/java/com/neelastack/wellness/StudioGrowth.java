package com.neelastack.wellness;

import java.util.*;
import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
class StudioGrowth {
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
    @GetMapping("/api/admin/growth")
    Map<String,Object> growth(){
        return Map.of("offers",db.queryForList("SELECT code,percent,starts::text,ends::text FROM studio_offer ORDER BY ends DESC"),
        "campaigns",db.queryForList("""
          WITH traffic AS (SELECT source,campaign,sum(hits) AS hits FROM visit WHERE day>=current_date-29 GROUP BY 1,2),
          sales AS (SELECT coalesce(o.source,'direct') source,coalesce(o.campaign,'direct') campaign,
          count(*) AS orders,count(*) FILTER(WHERE s.display_status IN ('paid','partial')) AS paid,
          sum(CASE WHEN o.status='paid' THEN greatest(0,o.amount-s.refunded) ELSE 0 END) AS net
          FROM payment_order o JOIN purchase_summary s USING(order_id) WHERE o.created_at>=current_date-29 GROUP BY 1,2)
          SELECT source,campaign,coalesce(hits,0) hits,coalesce(orders,0) orders,coalesce(paid,0) paid,coalesce(net,0) net
          FROM traffic FULL JOIN sales USING(source,campaign) ORDER BY net DESC LIMIT 100
          """));
    }
}