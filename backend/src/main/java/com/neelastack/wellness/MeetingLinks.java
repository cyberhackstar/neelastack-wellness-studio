package com.neelastack.wellness;

import java.util.Map;
import java.net.URI;
import java.net.http.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import tools.jackson.databind.json.JsonMapper;

@RestController
class MeetingLinks {
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final JsonMapper json;
    private final String id,secret,refresh;
    MeetingLinks(JsonMapper json,@Value("${MEET_CLIENT_ID:}") String id,@Value("${MEET_CLIENT_SECRET:}") String secret,
                 @Value("${MEET_REFRESH_TOKEN:}") String refresh){
        this.json=json;this.id=id;this.secret=secret;this.refresh=refresh;
    }
    private String encode(String s){return URLEncoder.encode(s,StandardCharsets.UTF_8);}
    private String post(HttpRequest.Builder req,String data,String field){
        try{
            var response=http.send(req.timeout(Duration.ofSeconds(10)).POST(HttpRequest.BodyPublishers.ofString(data)).build(),
                HttpResponse.BodyHandlers.ofString());
            if(response.statusCode()/100==2){
                String value=json.readTree(response.body()).path(field).asString("");
                if(!value.isBlank())return value;
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(java.io.IOException | RuntimeException ignored){ /* Do not log provider response or tokens. */ }
        throw new ResponseStatusException(BAD_GATEWAY);
    }
    @PostMapping("/api/admin/meeting")
    Map<String,String> create(){
        if(id.isBlank() || secret.isBlank() || refresh.isBlank()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        String token=post(HttpRequest.newBuilder(URI.create("https://oauth2.googleapis.com/token"))
            .header("Content-Type","application/x-www-form-urlencoded"),
            "grant_type=refresh_token&client_id="+encode(id)+"&client_secret="+encode(secret)+"&refresh_token="+encode(refresh),"access_token");
        String link=post(HttpRequest.newBuilder(URI.create("https://meet.googleapis.com/v2/spaces"))
            .header("Content-Type","application/json").header("Authorization","Bearer "+token),"{}","meetingUri");
        if(!link.matches("https://meet[.]google[.]com/[a-z]{3}-[a-z]{4}-[a-z]{3}")) throw new ResponseStatusException(BAD_GATEWAY);
        return Map.of("link",link);
    }
}