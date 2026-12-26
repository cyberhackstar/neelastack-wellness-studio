package com.neelastack.wellness;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
class StudentPractice {
    private final JdbcTemplate db;
    private final StudentAccess access;
    private static final ZoneId ZONE=ZoneId.of("Asia/Kolkata");
    StudentPractice(JdbcTemplate db, StudentAccess access){this.db=db;this.access=access;}
    record Plan(@NotNull @Pattern(regexp="calm|mobility|strength|habit") String goal,
                @NotNull @Pattern(regexp="new|regular") String level,
                @Min(3) @Max(60) int minutes,@NotNull @Pattern(regexp="[1-7]{1,7}") String weekdays){}
    record Note(@NotNull LocalDate day,@NotBlank @Size(max=1500) String entry){}
    record Review(@Min(1) @Max(5) int stars,@NotNull @Size(max=600) String comments){}

    @GetMapping("/api/student/routine")
    Map<String,Object> routine(@RequestHeader("X-Student") String key){
        String email=access.student(key);
        LocalDate today=LocalDate.now(ZONE);
        var days=db.queryForList("""
            SELECT day FROM practice_log WHERE email=?
            UNION SELECT (p.starts AT TIME ZONE 'Asia/Kolkata')::date
              FROM practice p JOIN reservation r ON r.practice_id=p.id
              WHERE r.email=? AND r.state='attended' AND NOT p.cancelled AND p.starts<=now()
            UNION SELECT (finished AT TIME ZONE 'Asia/Kolkata')::date FROM completion
              WHERE email=? AND finished IS NOT NULL
            ORDER BY 1 DESC
            """,LocalDate.class,email,email,email);
        int streak=0,best=0,run=0;
        LocalDate previous=null;
        boolean current=!days.isEmpty() && !days.getFirst().isBefore(today.minusDays(1));
        for(var date:days){
            run=date.plusDays(1).equals(previous)?run+1:1;
            if(run==1 && previous!=null)current=false;
            if(current)streak=run;
            best=Math.max(run,best);
            previous=date;
        }
        return Map.of("today",today.toString(),"days",days.stream().limit(7).map(LocalDate::toString).toList(),
            "total",days.size(),"streak",streak,"best",best,
            "plan",db.queryForList("SELECT goal,level,minutes,weekdays FROM student_plan WHERE email=?",email),
            "notes",db.queryForList("SELECT day::text,entry FROM reflection WHERE email=? ORDER BY day DESC",email),
            "reviews",db.queryForList("""
              SELECT r.practice_id AS id,v.stars,v.comments FROM class_review v JOIN reservation r ON r.id=v.reservation_id
              WHERE r.email=?
              """,email));
    }
    @PutMapping("/api/student/routine")
    @ResponseStatus(NO_CONTENT)
    void save(@RequestHeader("X-Student") String key,@Valid @RequestBody Plan p){
        String email=access.student(key);
        if(p.weekdays().chars().distinct().count()!=p.weekdays().length())throw new ResponseStatusException(BAD_REQUEST);
        db.update("""
          INSERT INTO student_plan(email,goal,level,minutes,weekdays) VALUES(?,?,?,?,?)
          ON CONFLICT(email) DO UPDATE SET goal=excluded.goal,level=excluded.level,minutes=excluded.minutes,
            weekdays=excluded.weekdays,updated=now()
          """,email,p.goal(),p.level(),p.minutes(),p.weekdays());
    }
    @PutMapping("/api/student/practised")
    @ResponseStatus(NO_CONTENT)
    void log(@RequestHeader("X-Student") String key){
        db.update("INSERT INTO practice_log VALUES(?,?) ON CONFLICT DO NOTHING",access.student(key),LocalDate.now(ZONE));
    }
    @PutMapping("/api/student/journal")
    @ResponseStatus(NO_CONTENT)
    void journal(@RequestHeader("X-Student") String key,@Valid @RequestBody Note note){
        String email=access.student(key);
        if(note.day().isAfter(LocalDate.now(ZONE)))throw new ResponseStatusException(BAD_REQUEST);
        db.update("""
            INSERT INTO reflection(email,day,entry) VALUES(?,?,?)
            ON CONFLICT(email,day) DO UPDATE SET entry=excluded.entry,updated=now()
            """,email,note.day(),note.entry().strip());
    }
    @DeleteMapping("/api/student/journal/{date}")
    @ResponseStatus(NO_CONTENT)
    void remove(@RequestHeader("X-Student") String key,@PathVariable LocalDate date){
        db.update("DELETE FROM reflection WHERE email=? AND day=?",access.student(key),date);
    }
    @PutMapping("/api/student/reviews/{id}")
    @ResponseStatus(NO_CONTENT)
    void review(@RequestHeader("X-Student") String key,@PathVariable long id,@Valid @RequestBody Review review){
        String email=access.student(key);
        if(db.update("""
            INSERT INTO class_review(reservation_id,stars,comments)
            SELECT r.id,?,? FROM reservation r JOIN practice p ON p.id=r.practice_id
            WHERE r.email=? AND p.id=? AND r.state='attended' AND NOT p.cancelled
              AND p.starts+p.minutes*interval '1 minute'<=now()
            ON CONFLICT(reservation_id) DO UPDATE SET stars=excluded.stars,comments=excluded.comments,updated=now()
            """,review.stars(),review.comments().strip(),email,id)==0)throw new ResponseStatusException(CONFLICT);
    }
}