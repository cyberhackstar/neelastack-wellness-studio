package com.neelastack.wellness;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@EnableScheduling
@RestController
class StudentAccess {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final JavaMailSender sender;
    private final String from;
    private final SecureRandom random = new SecureRandom();
    // Pending codes deliberately expire on restart of this single-instance service.
    private final String pepper = token();

    StudentAccess(JdbcTemplate db, TransactionTemplate tx, ObjectProvider<JavaMailSender> mail,
                  @Value("${studio.from:}") String from) {
        this.db = db;
        this.tx = tx;
        this.sender = mail.getIfAvailable();
        this.from = from;
    }

    private String token() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    record Login(@NotBlank @Email @Size(max=160) String email, @Size(max=6) String code) {
        String address() { return email.strip().toLowerCase(Locale.ROOT); }
    }

    @PostMapping("/api/student/code")
    @ResponseStatus(NO_CONTENT)
    void code(@Valid @RequestBody Login input) {
        if (sender == null || from.isBlank()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        String address = input.address();
        String code = Integer.toString(100000 + random.nextInt(900000));
        String digest = hash(pepper + address + code);
        int changed = db.update("""
            INSERT INTO login_code(email,digest) VALUES (?,?)
            ON CONFLICT(email) DO UPDATE SET digest=excluded.digest, issued=now(), attempts=0
            WHERE login_code.issued < now()-interval '60 seconds'
            """, address, digest);
        if (changed == 0) throw new ResponseStatusException(TOO_MANY_REQUESTS);
        try {
            send(address, "Your studio sign-in code", "Your code is " + code + ". It expires in 10 minutes. Do not share it.");
        } catch (RuntimeException e) {
            db.update("DELETE FROM login_code WHERE email=? AND digest=?", address, digest);
            throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        }
    }

    @PostMapping("/api/student/verify")
    Map<String,String> verify(@Valid @RequestBody Login input) {
        String email = input.address();
        String key = tx.execute(status -> {
            var rows = db.queryForList("""
                UPDATE login_code SET attempts=attempts+1 WHERE email=? AND attempts<5
                AND issued>now()-interval '10 minutes' RETURNING digest
                """, String.class, email);
            if (rows.isEmpty() || !MessageDigest.isEqual(rows.getFirst().getBytes(StandardCharsets.UTF_8),
                    hash(pepper + email + input.code()).getBytes(StandardCharsets.UTF_8))) return null;
            db.update("DELETE FROM login_code WHERE email=?", email);
            String secret = token();
            db.update("INSERT INTO student_session VALUES (?,?,now()+interval '8 hours')",hash(secret),email);
            return secret;
        });
        if (key == null) throw new ResponseStatusException(UNAUTHORIZED);
        return Map.of("key",key);
    }

    String student(String key) {
        return db.queryForList("SELECT email FROM student_session WHERE digest=? AND expires>now()",String.class,hash(key))
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED));
    }

    @PostMapping("/api/student/logout")
    @ResponseStatus(NO_CONTENT)
    void logout(@RequestHeader("X-Student") String key) {
        db.update("DELETE FROM student_session WHERE digest=?",hash(key));
    }

    boolean mailReady(){return sender!=null && !from.isBlank();}
    void send(String recipient,String subject,String body) {
        SimpleMailMessage msg = new SimpleMailMessage();
        msg.setFrom(from);
        msg.setTo(recipient);
        msg.setSubject(subject);
        msg.setText(body);
        sender.send(msg);
    }

    @Scheduled(fixedDelay=60000)
    void deliver() {
        db.update("DELETE FROM student_session WHERE expires<=now()");
        db.update("DELETE FROM login_code WHERE issued<now()-interval '10 minutes'");
        if (sender == null || from.isBlank()) return;
        db.update("""
            WITH due AS (
              UPDATE reservation r SET reminded=true FROM practice p WHERE r.practice_id=p.id
              AND r.state='booked' AND NOT r.reminded AND NOT p.cancelled
              AND p.starts BETWEEN now() AND now()+interval '30 minutes'
              RETURNING r.email,p.title,p.starts
            )
            INSERT INTO studio_mail(email,subject,message)
            SELECT email,'Your class starts soon',title || ' · ' ||
              to_char(starts AT TIME ZONE 'Asia/Kolkata','DD Mon HH24:MI') || ' IST. Open your student space to join.'
            FROM due
            """);
        db.update("""
            WITH due AS (
              UPDATE studio_pass SET reminded=true WHERE NOT reminded AND frozen_on IS NULL
              AND until_date BETWEEN (now() AT TIME ZONE 'Asia/Kolkata')::date
              AND (now() AT TIME ZONE 'Asia/Kolkata')::date+3 RETURNING email,plan,until_date
            )
            INSERT INTO studio_mail(email,subject,message)
            SELECT email,'Membership ending soon',plan || ' ends on ' || until_date ||
            ' IST. Contact your instructor if you want to renew.' FROM due
            """);
        for (var row : db.queryForList("SELECT * FROM studio_mail WHERE attempts<5 AND retry_at<=now() ORDER BY id LIMIT 25")) {
            try {
                send((String) row.get("email"),(String) row.get("subject"),(String) row.get("message"));
                db.update("DELETE FROM studio_mail WHERE id=?", row.get("id"));
            } catch (RuntimeException e) {
                db.update("UPDATE studio_mail SET attempts=attempts+1,retry_at=now()+interval '5 minutes' WHERE id=?",row.get("id"));
            }
        }
    }
}
