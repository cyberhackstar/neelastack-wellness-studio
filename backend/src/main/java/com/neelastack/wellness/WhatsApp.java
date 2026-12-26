package com.neelastack.wellness;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api")
class WhatsApp {
    private final StudentAccess access;
    private final JdbcTemplate db;
    private final JsonMapper json;
    private final String token,version,number,template,language;
    private final boolean enabled;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

    WhatsApp(StudentAccess access,JdbcTemplate db,JsonMapper json,Environment env){
        this.access=access; this.db=db; this.json=json;
        token=env.getProperty("WA_TOKEN","");
        version=env.getProperty("WA_GRAPH_VERSION","");
        number=env.getProperty("WA_PHONE_ID","");
        template=env.getProperty("WA_TEMPLATE","");
        language=env.getProperty("WA_LANGUAGE","");
        enabled="true".equals(env.getProperty("WA_ENABLED")) && !token.isBlank()
            && version.matches("v[0-9]+[.][0-9]+") && number.matches("[0-9]+")
            && template.matches("[a-z0-9_]+") && language.matches("[a-z]{2}(_[A-Z]{2})?");
    }

    record Choice(@NotNull @Pattern(regexp="[1-9][0-9]{7,14}") String phone,@AssertTrue boolean consent){}
    record Approval(@NotBlank @Email String email,@NotBlank String phone,@NotBlank String requested){}

    Map<String,Object> preference(String email){
        return Map.of("enabled",enabled,"choice",db.queryForList(
            "SELECT phone, approved IS NOT NULL AS confirmed FROM reminder_choice WHERE email=?",email)
            .stream().findFirst().orElse(Map.of()));
    }

    @PostMapping("/student/reminders")
    @ResponseStatus(NO_CONTENT)
    void optIn(@RequestHeader("X-Student") String key,@RequestBody @Valid Choice choice) {
        if(!enabled) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        db.update("""
            INSERT INTO reminder_choice(email,phone) VALUES (?,?)
            ON CONFLICT(email) DO UPDATE SET phone=excluded.phone,requested=now(),approved=null
            """,access.student(key),choice.phone());
    }
    @PostMapping("/student/reminders/stop")
    @ResponseStatus(NO_CONTENT)
    void stop(@RequestHeader("X-Student") String key){
        db.update("DELETE FROM reminder_choice WHERE email=?",access.student(key));
    }
    @PostMapping("/admin/reminders")
    @ResponseStatus(NO_CONTENT)
    void approve(@Valid @RequestBody Approval input){
        if(db.update("UPDATE reminder_choice SET approved=now() WHERE email=? AND phone=? AND requested=?::timestamptz AND approved IS NULL",
            input.email(),input.phone(),input.requested())!=1) throw new ResponseStatusException(CONFLICT);
    }

    List<Map<String,Object>> due(){
        return db.queryForList("""
          SELECT r.id, c.phone, to_char(p.starts AT TIME ZONE 'Asia/Kolkata','DD Mon YYYY HH24:MI') || ' IST' AS slot
          FROM reservation r JOIN practice p ON p.id=r.practice_id JOIN reminder_choice c ON c.email=r.email
          WHERE c.approved IS NOT NULL AND r.state='booked' AND NOT p.cancelled AND p.starts>now()
            AND p.starts<=now()+interval '30 minutes' AND NOT EXISTS(SELECT 1 FROM reminder_log l WHERE l.booking=r.id)
          ORDER BY p.starts LIMIT 30
          """);
    }

    @Scheduled(fixedDelay=60000)
    void remind(){
        if(!enabled) return;
        for(var row:due()){
            Object id=row.get("id");
            if(db.update("""
                INSERT INTO reminder_log(booking) SELECT r.id FROM reservation r JOIN practice p ON p.id=r.practice_id
                JOIN reminder_choice c ON c.email=r.email WHERE c.approved IS NOT NULL AND c.phone=? AND r.id=?
                AND r.state='booked' AND NOT p.cancelled AND p.starts>now() ON CONFLICT DO NOTHING
                """,row.get("phone"),id)==0) continue;
            var message=Map.of("messaging_product","whatsapp","to",row.get("phone"),"type","template",
                "template",Map.of("name",template,"language",Map.of("code",language),
                "components",List.of(Map.of("type","body","parameters",List.of(Map.of("type","text","text",row.get("slot")))))));
            try {
                var request=HttpRequest.newBuilder(URI.create("https://graph.facebook.com/"+version+"/"+number+"/messages"))
                    .timeout(Duration.ofSeconds(8)).header("Authorization","Bearer "+token)
                    .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(message))).build();
                var response=client.send(request,HttpResponse.BodyHandlers.ofString());
                boolean accepted=response.statusCode()/100==2 && !json.readTree(response.body()).path("messages").path(0).path("id").asString("").isBlank();
                db.update("UPDATE reminder_log SET state=? WHERE booking=?",accepted?"accepted":"failed",id);
            } catch(InterruptedException interrupted){Thread.currentThread().interrupt();return;}
            catch(Exception unavailable){ /* Unknown result stays held to avoid sending twice. */ }
        }
    }
}
