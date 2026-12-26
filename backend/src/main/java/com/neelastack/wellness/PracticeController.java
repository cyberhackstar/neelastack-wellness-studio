package com.neelastack.wellness;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api")
class PracticeController {
    private final JdbcTemplate db;
    @org.springframework.beans.factory.annotation.Autowired Memberships memberships;
    @org.springframework.beans.factory.annotation.Autowired WhatsApp whatsapp;
    private final StudentAccess access;
    PracticeController(JdbcTemplate db,StudentAccess access) { this.db=db; this.access=access; }

    record Event(@NotBlank @Size(max=80) String title, @NotNull @Future Instant starts,
                 @Min(10) @Max(240) int minutes, @Min(1) @Max(500) int capacity,
                 @NotNull @Size(max=500) @Pattern(regexp="https://(meet[.]google[.]com|([a-z0-9-]+[.])?zoom[.]us)/[^\\s]+") String meeting, @Email @Size(max=160) String invited,boolean prepaid) {
        Event(String title,Instant starts,int minutes,int capacity,String meeting,String invited){this(title,starts,minutes,capacity,meeting,invited,false);}
    }
    record Booking(long id, Long replace) {}

    @PostMapping("/admin/practice")
    @ResponseStatus(NO_CONTENT)
    @Transactional
    void publish(@Valid @RequestBody Event event) {
        String email=event.invited()==null || event.invited().isBlank()?null:event.invited().toLowerCase(Locale.ROOT);
        if(event.prepaid() && email==null) throw new ResponseStatusException(BAD_REQUEST);
        db.execute("LOCK TABLE practice IN SHARE ROW EXCLUSIVE MODE");
        var start=java.sql.Timestamp.from(event.starts());
        if (db.queryForObject("""
            SELECT count(*) FROM practice WHERE NOT cancelled AND
            (starts,minutes*interval '1 minute') OVERLAPS (?::timestamptz,?*interval '1 minute')
            """,Integer.class,start,event.minutes())>0) throw new ResponseStatusException(CONFLICT);
        db.update("INSERT INTO practice(title,starts,minutes,capacity,meeting,invited,prepaid) VALUES (?,?,?,?,?,?,?)",
            event.title().strip(),start,event.minutes(),email==null?event.capacity():1,event.meeting(),email,event.prepaid());
        if(email!=null) db.update("INSERT INTO studio_mail(email,subject,message) VALUES (?,?,?)",email,
            "Private appointment invitation","Sign in to your student space to reserve your private time. This is an invitation, not a confirmed booking.");
    }

    private static final String LIST = """
        SELECT p.id,p.title,p.starts,p.minutes,p.capacity,p.cancelled,p.prepaid,p.invited IS NOT NULL AS personal,
          p.capacity-(SELECT count(*) FROM reservation r WHERE r.practice_id=p.id AND r.state IN ('booked','attended')) AS available,
          (SELECT count(*) FROM reservation r WHERE r.practice_id=p.id AND r.state='waiting') AS waiting
        """;

    @GetMapping("/practice")
    List<Map<String,Object>> dates() {
        return db.queryForList(LIST+" FROM practice p WHERE invited IS NULL AND NOT cancelled AND starts>now() ORDER BY starts LIMIT 200");
    }

    @GetMapping("/admin/practice")
    Map<String,Object> roster() {
        return Map.of("passes",db.queryForList("SELECT email,plan,until_date::text AS expiry,frozen_on::text AS frozen FROM studio_pass ORDER BY until_date"),"dates",db.queryForList(LIST+",meeting,invited FROM practice p ORDER BY starts DESC"),
            "roster",db.queryForList("SELECT id,practice_id AS event,email,state FROM reservation WHERE state<>'cancelled' ORDER BY id"),
            "lessons",db.queryForList("SELECT * FROM lesson ORDER BY id"),
            "failed",db.queryForObject("SELECT count(*) FROM studio_mail WHERE attempts>=5",Integer.class));
    }

    @GetMapping("/student/dashboard")
    Map<String,Object> dashboard(@RequestHeader("X-Student") String key) {
        String email = access.student(key);
        db.update("INSERT INTO referral(email) SELECT ? WHERE EXISTS(SELECT 1 FROM studio_profile WHERE settings->>'rewards'='yes') ON CONFLICT DO NOTHING",email);
        return Map.of("referral",db.queryForList("SELECT code,(SELECT reward_target FROM studio_automation) AS target,coalesce(conversions,0) conversions FROM referral LEFT JOIN referrals USING(email) WHERE email=?",email).stream().findFirst().orElse(Map.of()),
            "invoices",db.queryForList("SELECT i.*,coalesce((SELECT sum(amount) FROM settled_refund r WHERE r.payment_id=i.payment_id),0) refunded FROM invoice i WHERE email=? ORDER BY id DESC",email),
            "reminders",whatsapp.preference(email),"billing",memberships.info(email),"pass",db.queryForList("""
                SELECT plan,expiry::text AS expiry FROM current_members WHERE email=? ORDER BY expiry DESC LIMIT 1
                """,email).stream().findFirst().orElse(Map.of()),"email",email,"dates",db.queryForList(LIST+" FROM practice p WHERE (invited IS NULL OR invited=?) AND NOT cancelled AND starts>now() ORDER BY invited NULLS LAST,starts LIMIT 200",email),"bookings",db.queryForList("""
            SELECT p.id,p.title,p.starts,p.minutes,r.state,p.cancelled,p.prepaid,p.invited IS NOT NULL AS personal,
              CASE WHEN r.state IN ('booked','attended') AND NOT p.cancelled
                AND now() BETWEEN p.starts-interval '15 minutes' AND p.starts+p.minutes*interval '1 minute'
                AND (NOT p.prepaid OR EXISTS(SELECT 1 FROM purchase_summary x WHERE x.order_id=r.credit AND x.display_status='paid'))
                THEN p.meeting END AS meeting
            FROM reservation r JOIN practice p ON p.id=r.practice_id
            WHERE r.email=? AND r.state<>'cancelled' ORDER BY p.starts
            """,email),
            "orders",db.queryForList("""
                SELECT o.order_id,o.payment_id,coalesce(po.label,p.name) AS name,o.amount,o.refunded,o.display_status AS status,o.created_at,o.paid_at,
                    (SELECT amount FROM refund_request WHERE order_id=o.order_id AND state IN ('unknown','pending')) AS reviewing
                FROM purchase_summary o
                JOIN payment_order po ON po.order_id=o.order_id
                JOIN product p ON o.slug=p.slug WHERE lower(o.email)=? ORDER BY o.created_at DESC
                """,email),
            "lessons",db.queryForList("""
                SELECT l.*,p.name,c.lesson_id IS NOT NULL AS done,
                  coalesce(st.favourite,false) AS favourite,coalesce(st.position_seconds,0) AS seconds FROM lesson l JOIN product p ON p.slug=l.slug
                LEFT JOIN lesson_state st ON st.lesson_id=l.id AND st.email=?
                LEFT JOIN completion c ON c.lesson_id=l.id AND c.email=?
                WHERE EXISTS (SELECT 1 FROM lesson_access o WHERE o.slug=l.slug AND o.email=?)
                ORDER BY l.slug,l.id
                """,email,email,email));
    }

    private void notice(long id,String email,String subject) {
        db.update("""
            INSERT INTO studio_mail(email,subject,message)
            SELECT ?,?,title || ' · ' || to_char(starts AT TIME ZONE 'Asia/Kolkata','DD Mon YYYY HH24:MI') ||
            ' IST. Check your student space for details.' FROM practice WHERE id=?
            """,email,subject,id);
    }

    @PostMapping("/student/book")
    @Transactional
    Map<String,String> book(@RequestHeader("X-Student") String key,@RequestBody Booking input) {
        String email=access.student(key);
        long id=input.id();
        long old=input.replace()==null ? id : input.replace();
        // Lock account first, then both classes in ascending order, including during a move.
        db.queryForList("SELECT pg_advisory_xact_lock(hashtext(?))",email);
        if (db.queryForList("SELECT id FROM practice WHERE id IN (?,?) AND (invited IS NULL OR invited=?) AND NOT cancelled AND starts>clock_timestamp() ORDER BY id FOR UPDATE",old,id,email)
                .size()!=(old==id?1:2)) throw new ResponseStatusException(CONFLICT);
        if (db.queryForObject("""
            SELECT count(*) FROM reservation r JOIN practice p ON p.id=r.practice_id JOIN practice target ON target.id=?
            WHERE r.email=? AND r.state<>'cancelled' AND NOT p.cancelled AND (p.id=? OR (p.id<>? AND
            (p.starts,p.minutes*interval '1 minute') OVERLAPS (target.starts,target.minutes*interval '1 minute')))
            """,Integer.class,id,email,id,old)>0) throw new ResponseStatusException(CONFLICT);
        boolean full=Boolean.TRUE.equals(db.queryForObject("""
            SELECT capacity <= (SELECT count(*) FROM reservation WHERE practice_id=? AND state IN ('booked','attended'))
            FROM practice WHERE id=? AND starts>clock_timestamp()
            """,Boolean.class,id,id));
        if (old!=id) {
            if (db.queryForObject("SELECT count(DISTINCT (invited IS NULL,prepaid)) FROM practice WHERE id IN (?,?)",Integer.class,old,id)>1)
                throw new ResponseStatusException(CONFLICT);
            if (full) throw new ResponseStatusException(CONFLICT);
            release(old,email);
        }
        String state=full?"waiting":"booked";
        String credit=null;
        int unit=1;
        if(Boolean.TRUE.equals(db.queryForObject("SELECT prepaid FROM practice WHERE id=?",Boolean.class,id))){
            if(full) throw new ResponseStatusException(CONFLICT);
            var candidate=db.queryForList("SELECT order_id,unit FROM free_units WHERE email=? ORDER BY paid_at,order_id,unit LIMIT 1",email)
                .stream().findFirst().orElseThrow(()->new ResponseStatusException(PAYMENT_REQUIRED));
            credit=(String)candidate.get("order_id");
            unit=((Number)candidate.get("unit")).intValue();
            db.queryForList("SELECT order_id FROM payment_order WHERE order_id=? FOR UPDATE",credit);
            if(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM free_units WHERE order_id=? AND unit=? AND email=?)",Boolean.class,credit,unit,email)))
                throw new ResponseStatusException(CONFLICT);
        }
        db.update("INSERT INTO reservation(practice_id,email,state,credit,credit_unit) VALUES (?,?,?,?,?)",id,email,state,credit,unit);
        notice(id,email,full?"Added to waitlist":"Seat confirmed");
        return Map.of("state",state);
    }

    private void release(long id,String email) {
        if (db.update("UPDATE reservation SET state='cancelled' WHERE practice_id=? AND email=? AND state IN ('booked','waiting')",id,email)==0)
            throw new ResponseStatusException(CONFLICT);
        notice(id,email,"Reservation cancelled");
        var promoted=db.queryForList("""
            UPDATE reservation SET state='booked' WHERE id=(
              SELECT id FROM reservation WHERE practice_id=? AND state='waiting' ORDER BY id LIMIT 1)
              AND (SELECT count(*) FROM reservation WHERE practice_id=? AND state IN ('booked','attended'))
                < (SELECT capacity FROM practice WHERE id=?) RETURNING email
            """,String.class,id,id,id);
        promoted.forEach(addr -> notice(id,addr,"A seat opened up · booking confirmed"));
    }

    @PostMapping("/student/cancel/{id}")
    @ResponseStatus(NO_CONTENT)
    @Transactional
    void cancel(@RequestHeader("X-Student") String key,@PathVariable long id) {
        String email=access.student(key);
        if (db.queryForList("SELECT id FROM practice WHERE id=? AND starts>now() AND NOT cancelled FOR UPDATE",id).isEmpty())
            throw new ResponseStatusException(CONFLICT);
        release(id,email);
    }

    @PostMapping("/admin/cancel/{id}")
    @ResponseStatus(NO_CONTENT)
    @Transactional
    void close(@PathVariable long id) {
        if(db.update("UPDATE practice SET cancelled=true WHERE id=? AND NOT cancelled AND starts>now()",id)==0)
            throw new ResponseStatusException(CONFLICT);
        db.queryForList("SELECT email FROM reservation WHERE practice_id=? AND state<>'cancelled'",String.class,id)
            .forEach(email -> notice(id,email,"Class cancelled by instructor"));
        db.update("UPDATE reservation SET credit=NULL WHERE practice_id=?",id);
    }

    @PostMapping("/admin/attend/{id}")
    @ResponseStatus(NO_CONTENT)
    void attend(@PathVariable long id) {
        if (db.update("""
            UPDATE reservation r SET state='attended' FROM practice p
            WHERE r.id=? AND p.id=r.practice_id AND NOT p.cancelled AND p.starts<=now() AND r.state='booked'
            """,id)==0) throw new ResponseStatusException(CONFLICT);
    }

    record Lesson(@NotBlank @Size(max=60) String slug,@NotBlank @Size(max=100) String title,
        @NotNull @Size(max=500) @Pattern(regexp="private:[A-Za-z0-9_-]{1,120}[.]mp4|https://(vimeo[.]com|www[.]youtube[.]com|youtu[.]be)/[^\\s]+") String url) {}

    @PostMapping("/admin/lesson")
    @ResponseStatus(NO_CONTENT)
    void lesson(@Valid @RequestBody Lesson item) {
        if(db.update("INSERT INTO lesson(slug,title,url) SELECT slug,?,? FROM product WHERE slug=?",item.title(),item.url(),item.slug())==0)
            throw new ResponseStatusException(BAD_REQUEST);
    }

    @DeleteMapping("/admin/lesson/{id}")
    @ResponseStatus(NO_CONTENT)
    void remove(@PathVariable long id) { db.update("DELETE FROM lesson WHERE id=?",id); }

    record Progress(Boolean favourite,Integer seconds){}
    @PutMapping("/student/lessons/{id}")
    @ResponseStatus(NO_CONTENT)
    void progress(@RequestHeader("X-Student") String key,@PathVariable long id,@RequestBody Progress input){
        String email=access.student(key);
        Integer seconds=input.seconds();
        if((input.favourite()==null && seconds==null) || (seconds!=null && (seconds<0 || seconds>86400)))
            throw new ResponseStatusException(BAD_REQUEST);
        if(db.update("""
          INSERT INTO lesson_state(email,lesson_id,favourite,position_seconds)
          SELECT ?,l.id,coalesce(?::boolean,false),coalesce(?::int,0) FROM lesson l
          WHERE l.id=? AND EXISTS(SELECT 1 FROM lesson_access a WHERE a.slug=l.slug AND a.email=?)
          ON CONFLICT(email,lesson_id) DO UPDATE SET updated=now(),
            favourite=coalesce(?::boolean,lesson_state.favourite),position_seconds=coalesce(?::int,lesson_state.position_seconds)
          """,email,input.favourite(),seconds,id,email,input.favourite(),seconds)==0)
            throw new ResponseStatusException(NOT_FOUND);
    }

    @PostMapping("/student/complete/{id}")
    @ResponseStatus(NO_CONTENT)
    void complete(@RequestHeader("X-Student") String key,@PathVariable long id) {
        String email=access.student(key);
        db.update("""
            INSERT INTO completion(lesson_id,email) SELECT l.id,? FROM lesson l WHERE l.id=? AND EXISTS
            (SELECT 1 FROM lesson_access o WHERE o.email=? AND o.slug=l.slug)
            ON CONFLICT DO NOTHING
            """,email,id,email);
    }

    record Pass(@Email @NotBlank @Size(max=160) String email,
                @NotNull @Pattern(regexp="Essential|Signature|Private") String plan,
                @NotNull LocalDate expiry) {}

    @PutMapping("/admin/pass")
    @Transactional
    @ResponseStatus(NO_CONTENT)
    void grant(@Valid @RequestBody Pass pass) {
        if(pass.expiry().isBefore(LocalDate.now(ZoneId.of("Asia/Kolkata"))))
            throw new ResponseStatusException(BAD_REQUEST);
        String email=pass.email().toLowerCase(Locale.ROOT);
        if(db.update("""
            INSERT INTO studio_pass(email,plan,until_date) VALUES (?,?,?)
            ON CONFLICT(email) DO UPDATE SET plan=excluded.plan,until_date=excluded.until_date,reminded=false WHERE studio_pass.frozen_on IS NULL
            """,email,pass.plan(),java.sql.Date.valueOf(pass.expiry()))==0) throw new ResponseStatusException(CONFLICT);
        db.update("INSERT INTO studio_mail(email,subject,message) VALUES (?,?,?)",email,
                "Your membership was updated",pass.plan()+" access through "+pass.expiry()+" IST. No automatic renewal.");
    }

    @PostMapping("/admin/pass/{action}")
    @Transactional
    @ResponseStatus(NO_CONTENT)
    void freeze(@Valid @RequestBody Pass pass,@PathVariable String action){
        String email=pass.email().toLowerCase(Locale.ROOT);
        db.queryForList("SELECT pg_advisory_xact_lock(hashtext(?))",email);
        LocalDate today=LocalDate.now(ZoneId.of("Asia/Kolkata"));
        int updated=switch(action){
            case "freeze" -> db.update("""
                UPDATE studio_pass SET frozen_on=? WHERE email=? AND plan=? AND until_date=? AND until_date>=? AND frozen_on IS NULL
                """,today,email,pass.plan(),pass.expiry(),today);
            case "resume" -> db.update("""
                UPDATE studio_pass SET until_date=until_date+(?::date-frozen_on),frozen_on=NULL,reminded=false
                WHERE email=? AND plan=? AND until_date=? AND frozen_on IS NOT NULL
                """,today,email,pass.plan(),pass.expiry());
            case "change" -> db.update("""
                UPDATE studio_pass SET plan=? WHERE email=? AND until_date=? AND until_date>=? AND frozen_on IS NULL
                """,pass.plan(),email,pass.expiry(),today);
            default -> throw new ResponseStatusException(BAD_REQUEST);
        };
        if(updated!=1)throw new ResponseStatusException(CONFLICT);
        db.update("INSERT INTO studio_mail(email,subject,message) VALUES(?,?,?)",email,"Studio pass updated",
            "Your instructor updated your "+pass.plan()+" pass ("+action+"). Sign in to check access. This does not change a payment mandate.");
    }

    @PostMapping("/admin/revoke")
    @Transactional
    @ResponseStatus(NO_CONTENT)
    void revoke(@Valid @RequestBody Pass pass) {
        if(db.update("DELETE FROM studio_pass WHERE email=? AND plan=? AND until_date=?",
                pass.email(),pass.plan(),java.sql.Date.valueOf(pass.expiry()))==0) throw new ResponseStatusException(CONFLICT);
        db.update("INSERT INTO studio_mail(email,subject,message) VALUES (?,?,?)",pass.email(),
                "Your membership has ended","Contact the studio if you have questions about access.");
    }

    record Copy(@NotBlank @Size(max=280) String intro,@NotBlank @Size(max=900) String bio,
        @NotNull @Pattern(regexp="(https://(www[.])?instagram[.]com/[^\\s]{1,160})?") String instagram,
        @NotNull @Pattern(regexp="(https://(www[.])?youtube[.]com/[^\\s]{1,160})?") String youtube,
        @NotNull @Pattern(regexp="([1-9][0-9]{7,14})?") String whatsapp) {}

    @GetMapping("/copy")
    Map<String,Object> copy() {
        return db.queryForList("SELECT intro,bio,instagram,youtube,whatsapp FROM studio_copy").stream().findFirst().orElse(Map.of());
    }

    @PutMapping("/admin/copy")
    @ResponseStatus(NO_CONTENT)
    void save(@Valid @RequestBody Copy c) {
        db.update("""
            INSERT INTO studio_copy VALUES (1,?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET
            intro=excluded.intro,bio=excluded.bio,instagram=excluded.instagram,youtube=excluded.youtube,whatsapp=excluded.whatsapp
            """,c.intro(),c.bio(),c.instagram(),c.youtube(),c.whatsapp());
    }
}
