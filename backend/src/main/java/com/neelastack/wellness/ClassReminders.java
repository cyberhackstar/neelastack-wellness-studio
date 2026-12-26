package com.neelastack.wellness;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
class ClassReminders {
    private final StudioLicence licence;
    private final JdbcTemplate db;
    private final StudentAccess access;
    private final BrowserPush sender;
    ClassReminders(JdbcTemplate db,StudentAccess access,BrowserPush sender,StudioLicence licence){
        this.licence=licence;
        this.db=db;this.access=access;this.sender=sender;
    }
    @GetMapping("/api/student/push")
    Map<String,Object> config(@RequestHeader("X-Student") String key){
        String email=access.student(key);
        return Map.of("key",licence.enabled("push")?sender.publicKey():"","total",db.queryForObject("select count(*) from push_device where email=?",Integer.class,email));
    }
    record Device(String endpoint,boolean check){}
    @PutMapping("/api/student/push")
    Map<String,Boolean> subscribe(@RequestHeader("X-Student") String key,@RequestBody Device d){
        String email=access.student(key);
        if(sender.publicKey().isBlank()||!BrowserPush.allowed(d.endpoint()))throw new ResponseStatusException(BAD_REQUEST);
        if(!d.check()){
            db.update("insert into push_device(email,endpoint) values(?,?) on conflict do nothing",email,d.endpoint());
        }
        boolean active=Boolean.TRUE.equals(db.queryForObject("select exists(select from push_device where email=? and endpoint=?)",
                Boolean.class,email,d.endpoint()));
        if(!active&&!d.check())throw new ResponseStatusException(CONFLICT);
        return Map.of("active",active);
    }
    @DeleteMapping("/api/student/push")
    @ResponseStatus(NO_CONTENT)
    void disable(@RequestHeader("X-Student") String key){
        db.update("delete from push_device where email=?",access.student(key));
    }

    // Claim before sending so restarts and overlapping workers cannot send the same alert twice.
    private final java.util.concurrent.ExecutorService worker=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicBoolean running=new java.util.concurrent.atomic.AtomicBoolean();
    @jakarta.annotation.PreDestroy void stop(){worker.shutdownNow();}
    @Scheduled(fixedDelay=30000)
    void tick(){
        if(!licence.enabled("push") || sender.publicKey().isBlank() || !running.compareAndSet(false,true))return;
        worker.execute(()->{
            try{remind();}
            catch(RuntimeException e){log.warn("Reminder batch failed ({})",e.getClass().getSimpleName());}
            finally{running.set(false);}
        });
    }

    void remind(){
        if(sender.publicKey().isBlank())return;
        var due=db.queryForList("""
            SELECT d.id,d.endpoint,r.id AS seat,p.starts
              FROM push_device d JOIN reservation r ON r.email=d.email JOIN practice p ON p.id=r.practice_id
             WHERE r.state='booked' AND NOT p.cancelled AND p.starts>now() AND p.starts<=now()+interval '15 minutes'
               AND NOT EXISTS(SELECT FROM push_delivery l WHERE l.device=d.id AND l.reservation_id=r.id AND l.starts=p.starts)
             ORDER BY p.starts,d.id LIMIT 100
            """);
        for(var row:due){
            var ttl=db.queryForList("""
                INSERT INTO push_delivery(device,reservation_id,starts)
                  SELECT d.id,r.id,p.starts FROM push_device d JOIN reservation r ON r.email=d.email
                    JOIN practice p ON p.id=r.practice_id
                  WHERE d.id=? AND r.id=? AND p.starts=? AND NOT p.cancelled AND r.state='booked' AND p.starts>now()
                  ON CONFLICT DO NOTHING RETURNING greatest(1,floor(extract(epoch from starts-now()))::int)
                """,Integer.class,row.get("id"),row.get("seat"),row.get("starts"));
            if(ttl.isEmpty())continue;
            try{
                int status=sender.deliver((String)row.get("endpoint"),ttl.getFirst());
                if(status==404||status==410)db.update("delete from push_device where id=?",row.get("id"));
                else if(status>=300)log.warn("Browser reminder rejected with status {}",status);
            }catch(InterruptedException e){Thread.currentThread().interrupt();return;}
            catch(Exception e){log.warn("Browser reminder failed ({})",e.getClass().getSimpleName());}
        }
    }
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(ClassReminders.class);
}
