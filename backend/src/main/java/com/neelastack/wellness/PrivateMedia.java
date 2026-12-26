package com.neelastack.wellness;

import java.nio.file.*;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
class PrivateMedia {
    private final StudentAccess access;
    private final JdbcTemplate db;
    private final Path root;
    @Value("${UPLOAD_ROOT:/uploads}") private String uploads;
    PrivateMedia(StudentAccess access,JdbcTemplate db,@Value("${MEDIA_ROOT:/media}") String path) {
        this.access=access;
        this.db=db;
        this.root=Path.of(path).toAbsolutePath().normalize();
    }

    @PostMapping("/api/student/play/{id}")
    ResponseEntity<Void> ticket(@RequestHeader("X-Student") String key,@PathVariable long id) {
        String email=access.student(key);
        String secret=UUID.randomUUID().toString();
        if(db.update("""
            INSERT INTO playback(digest,session_digest,lesson,expires)
            SELECT ?,?,l.id,now()+interval '2 hours' FROM lesson l JOIN lesson_access a ON a.slug=l.slug
            WHERE l.id=? AND a.email=? AND l.url LIKE 'private:%'
            """,StudentAccess.hash(secret),StudentAccess.hash(key),id,email)!=1)
            throw new ResponseStatusException(NOT_FOUND);
        var cookie=ResponseCookie.from("playback",secret).httpOnly(true).secure(true).sameSite("Strict")
            .path("/api/media/"+id).maxAge(Duration.ofHours(2)).build();
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE,cookie.toString()).build();
    }

    @GetMapping("/api/media/{id}")
    ResponseEntity<FileSystemResource> video(@CookieValue(value="playback",defaultValue="") String token,@PathVariable long id) {
        String name=db.queryForList("""
            SELECT substring(l.url from 9) FROM playback t JOIN student_session s ON s.digest=t.session_digest
            JOIN lesson l ON l.id=t.lesson JOIN lesson_access a ON a.slug=l.slug AND a.email=s.email
            WHERE t.digest=? AND l.id=? AND t.expires>now() AND s.expires>now() AND l.url LIKE 'private:%'
            """,String.class,StudentAccess.hash(token),id).stream().findFirst()
            .orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        Path source=name.matches("studio_[a-f0-9-]{36}[.]mp4")?Path.of(uploads):root;
        if(!name.matches("[A-Za-z0-9_-]{1,120}[.]mp4") || !Files.isRegularFile(source.resolve(name),LinkOption.NOFOLLOW_LINKS))
            throw new ResponseStatusException(NOT_FOUND);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType("video/mp4"))
            .body(new FileSystemResource(source.resolve(name)));
    }

    @Scheduled(fixedDelay=3600000)
    void purge(){ db.update("DELETE FROM playback WHERE expires<=now()"); }
}
