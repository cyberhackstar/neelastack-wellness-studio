package com.neelastack.wellness;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api")
class StudioTools {
    private final JdbcTemplate db;
    StudioTools(JdbcTemplate db){this.db=db;}

    record Block(@NotNull @Pattern(regexp="notice|faq|testimonial|link") String kind,
            @NotBlank @Size(max=120) String heading,@NotBlank @Size(max=600) String body,
            @Min(0) @Max(999) int position,boolean published){}

    @GetMapping("/editorial")
    List<Map<String,Object>> publicBlocks(){
        return db.queryForList("SELECT * FROM editorial WHERE published ORDER BY position,id");
    }

    @GetMapping("/admin/tools")
    Map<String,Object> tools(){
        return Map.of("reviews",db.queryForList("""
            SELECT p.title,p.starts,v.stars,v.comments FROM class_review v
            JOIN reservation r ON r.id=v.reservation_id JOIN practice p ON p.id=r.practice_id
            WHERE NOT p.cancelled ORDER BY v.updated DESC LIMIT 100
            """),"blocks",db.queryForList("SELECT * FROM editorial ORDER BY position,id"),
            "contacts",db.queryForList("SELECT email,phone,approved,requested::text AS requested FROM reminder_choice ORDER BY reminder_choice.requested DESC"),
            "subscriptions",db.queryForList("""
                SELECT c.id,c.email,c.plan,c.state,c.created_at,max(r.paid_until) AS through_date
                FROM recurring c LEFT JOIN renewal r ON c.id=r.contract GROUP BY c.id ORDER BY c.created_at DESC
                """),
            "stats",db.queryForMap("""
               SELECT (SELECT count(DISTINCT email) FROM current_members) AS members,
               (SELECT count(*) FROM registration WHERE created_at>now()-interval '30 days') AS leads,
               (SELECT count(*) FROM practice WHERE starts>now() AND NOT cancelled AND invited IS NOT NULL) AS invitations,
               (SELECT count(*) FROM reminder_log WHERE state<>'accepted' AND attempted>now()-interval '30 days') AS uncertain,
               (SELECT coalesce(sum(r.amount-coalesce((SELECT sum(s.amount) FROM settled_refund s
                WHERE s.payment_id=r.payment_id),0)),0) FROM renewal r WHERE recorded>now()-interval '30 days') AS renewals
               """),
            "sessions",db.queryForList("""
                SELECT p.title,count(DISTINCT p.id) AS sessions,count(r.id) AS reserved,
                    count(r.id) FILTER(WHERE r.state='attended') AS attended
                FROM practice p LEFT JOIN reservation r ON p.id=r.practice_id AND r.state IN ('attended','booked')
                WHERE NOT p.cancelled AND p.starts>now()-interval '30 days' AND p.starts+p.minutes*interval '1 minute'<=now()
                GROUP BY p.title ORDER BY reserved DESC
                """));
    }

    @PostMapping("/admin/editorial/{id}")
    @ResponseStatus(NO_CONTENT)
    void save(@PathVariable long id,@Valid @RequestBody Block block){
        if("link".equals(block.kind()) && !block.body().matches("https://[a-zA-Z0-9.-]+(?:/[^\\s]*)?"))
            throw new ResponseStatusException(BAD_REQUEST);
        if(id==0) db.update("INSERT INTO editorial(kind,heading,body,position,published) VALUES (?,?,?,?,?)",
            block.kind(),block.heading(),block.body(),block.position(),block.published());
        else if(db.update("UPDATE editorial SET kind=?,heading=?,body=?,position=?,published=? WHERE id=?",
            block.kind(),block.heading(),block.body(),block.position(),block.published(),id)==0)
            throw new ResponseStatusException(NOT_FOUND);
    }
    @DeleteMapping("/admin/editorial/{id}")
    @ResponseStatus(NO_CONTENT)
    void delete(@PathVariable long id){db.update("DELETE FROM editorial WHERE id=?",id);}
}
