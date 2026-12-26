package com.neelastack.wellness;

import java.security.Principal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/admin")
class StudioDesk {
    private final JdbcTemplate db;
    StudioDesk(JdbcTemplate db){this.db=db;}

    @GetMapping("/leads")
    List<Map<String,Object>> leads(){
        return db.queryForList("""
          SELECT registration_id AS id,stage,follow_up::text AS due,note,actor,revision,
            coalesce(follow_up<=(now() AT TIME ZONE 'Asia/Kolkata')::date,false) AS pending
          FROM lead_action
          """);
    }
    record Action(String stage,LocalDate due,String note,int revision){}
    @org.springframework.transaction.annotation.Transactional
    @PutMapping("/leads/{id}")
    @ResponseStatus(NO_CONTENT)
    void update(@PathVariable long id,@RequestBody Action action,Principal principal){
        if(action.stage()==null || !Set.of("New","Contacted","Trial booked","Joined","Closed").contains(action.stage())
           || action.note()==null || action.note().length()>800 || action.revision()<0)throw new ResponseStatusException(BAD_REQUEST);
        LocalDate due=Set.of("Joined","Closed").contains(action.stage())?null:action.due();
        int count=action.revision()==0?db.update("""
          INSERT INTO lead_action(registration_id,stage,follow_up,note,actor,revision)
          SELECT id,?,?,?,?,1 FROM registration WHERE id=? ON CONFLICT DO NOTHING
          """,action.stage(),due,action.note().strip(),principal.getName(),id):
          db.update("""
            UPDATE lead_action SET stage=?,follow_up=?,note=?,actor=?,revision=revision+1,updated=now()
            WHERE registration_id=? AND revision=?
            """,action.stage(),due,action.note().strip(),principal.getName(),id,action.revision());
        if(count!=1)throw new ResponseStatusException(CONFLICT);
        db.update("UPDATE registration SET status=? WHERE id=?",action.stage().equals("New")?"new":"contacted",id);
    }
    @GetMapping("/desk")
    Map<String,Object> desk(){
        return Map.of("today",db.queryForList("""
            SELECT p.title,p.starts,p.capacity,count(r.id) AS booked FROM practice p
            LEFT JOIN reservation r ON r.practice_id=p.id AND r.state IN ('attended','booked')
            WHERE (p.starts AT TIME ZONE 'Asia/Kolkata')::date=(now() AT TIME ZONE 'Asia/Kolkata')::date
            AND NOT p.cancelled GROUP BY p.id ORDER BY p.starts
            """),"members",db.queryForList("""
            WITH members AS (SELECT email,max(expiry) AS expiry FROM current_members GROUP BY email),
            attendance AS (SELECT r.email,max(p.starts) AS last FROM reservation r JOIN practice p ON p.id=r.practice_id
              WHERE r.state='attended' AND NOT p.cancelled GROUP BY r.email)
            SELECT email,expiry::text AS expiry,last AS attended,
              expiry<=(now() AT TIME ZONE 'Asia/Kolkata')::date+7 AS expiring
              FROM members LEFT JOIN attendance USING(email)
              WHERE last IS NULL OR last<now()-interval '30 days' OR expiry<=(now() AT TIME ZONE 'Asia/Kolkata')::date+7
              ORDER BY expiry LIMIT 100
            """),"income",db.queryForList("""
            WITH payments AS (
              SELECT paid_at AS ts,amount-refunded AS net FROM purchase_summary WHERE status='paid'
              UNION ALL SELECT r.recorded,r.amount-coalesce((SELECT sum(s.amount) FROM settled_refund s WHERE s.payment_id=r.payment_id),0) FROM renewal r)
            SELECT to_char(ts AT TIME ZONE 'Asia/Kolkata','YYYY-MM') AS month,sum(net) AS net
              FROM payments WHERE ts>=(date_trunc('month',now() AT TIME ZONE 'Asia/Kolkata') AT TIME ZONE 'Asia/Kolkata') - interval '11 months'
              GROUP BY 1 ORDER BY 1 DESC
            """),"activity",db.queryForList("SELECT actor,operation,resource,created FROM studio_activity ORDER BY id DESC LIMIT 50"));
    }
    record Lookup(String email){}
    @PostMapping("/student-summary")
    Map<String,Object> summary(@RequestBody Lookup input){
        if(input.email()==null || input.email().isBlank() || input.email().length()>160)throw new ResponseStatusException(BAD_REQUEST);
        String email=input.email().strip().toLowerCase(Locale.ROOT);
        return Map.of("passes",db.queryForList("SELECT plan,expiry::text AS expiry FROM current_members WHERE email=?",email),
          "classes",db.queryForList("""
            SELECT p.starts,p.title,CASE WHEN p.cancelled THEN 'cancelled' ELSE r.state END AS state
            FROM reservation r JOIN practice p ON r.practice_id=p.id WHERE r.email=? ORDER BY p.starts DESC LIMIT 100
            """,email),"purchases",db.queryForList("""
            SELECT i.item,i.issued,i.amount-coalesce((SELECT sum(s.amount) FROM settled_refund s WHERE s.payment_id=i.payment_id),0) AS net
            FROM invoice i WHERE i.email=? ORDER BY issued DESC LIMIT 100
            """,email));
    }
}