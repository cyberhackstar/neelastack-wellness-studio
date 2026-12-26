package com.neelastack.wellness;

import java.util.*;
import java.security.SecureRandom;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/admin")
class StudioTeam {
    private final JdbcTemplate db;
    private final StudentAccess mail;
    private final String ownerEmail, owner;
    private final SecureRandom random=new SecureRandom();
    private record Challenge(String code,long expires,int attempts){}
    private record Session(String user,long expires){}
    private final Map<String,Challenge> pending=new ConcurrentHashMap<>();
    private final Map<String,Session> sessions=new ConcurrentHashMap<>();
    StudioTeam(JdbcTemplate db,StudentAccess mail,@Value("${ADMIN_EMAIL:}") String email,
               @Value("${spring.security.user.name}") String owner){
        this.db=db;this.mail=mail;this.ownerEmail=email;this.owner=owner;
    }
    boolean allowed(Authentication auth,HttpServletRequest req){
        String user=auth.getName();
        if(!auth.isAuthenticated() || auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) return false;
        if(!user.equals(owner) || !ownerEmail.isBlank()){
            Session s=sessions.get(StudentAccess.hash(Objects.toString(req.getHeader("X-Studio"),"")));
            if(s==null || !user.equals(s.user()) || s.expires()<System.currentTimeMillis())return false;
        }
        if(user.equals(owner))return true;
        String path=req.getRequestURI().substring(req.getContextPath().length());
        return auth.getAuthorities().stream().anyMatch(a->switch(a.getAuthority()){
            case "ROLE_SALES" -> (req.getMethod().equals("GET") && (path.equals("/api/admin/registrations") || path.equals("/api/admin/leads"))) ||
                (req.getMethod().equals("PUT") && path.matches("/api/admin/(registrations|leads)/[0-9]+"));
            case "ROLE_SCHEDULE" -> path.matches("/api/admin/(classes|batches)(/[a-zA-Z0-9-]+)?");
            default -> false;
        });
    }
    record Login(String code){}
    @PostMapping("/session")
    synchronized Map<String,String> login(Authentication auth,@RequestBody Login input){
        var user=auth.getName();
        String role=auth.getAuthorities().iterator().next().getAuthority().replace("ROLE_","");
        String email=user.equals(owner)?ownerEmail:db.queryForObject("SELECT email FROM studio_staff WHERE username=?",String.class,user);
        if(user.equals(owner) && ownerEmail.isBlank()) return Map.of("role",role);
        long now=System.currentTimeMillis();
        sessions.values().removeIf(s->s.expires()<=now);
        pending.values().removeIf(c->c.expires()<=now);
        Challenge previous=pending.get(user);
        if(input.code()==null || input.code().isBlank()){
            if(previous==null || previous.expires()-now<240000){
                String code=String.valueOf(100000+random.nextInt(900000));
                mail.send(email,"Studio administrator verification","Your administrator code is "+code+". It expires in five minutes.");
                pending.put(user,new Challenge(code,now+300000,0));
            }
            return Map.of("role","VERIFY");
        }
        if(previous==null || previous.attempts()>=5) throw new ResponseStatusException(UNAUTHORIZED);
        if(!previous.code().equals(input.code())){
            pending.put(user,new Challenge(previous.code(),previous.expires(),previous.attempts()+1));
            throw new ResponseStatusException(UNAUTHORIZED);
        }
        pending.remove(user);
        byte[] bytes=new byte[32];random.nextBytes(bytes);
        String token=HexFormat.of().formatHex(bytes);
        sessions.put(StudentAccess.hash(token),new Session(user,now+3600000));
        return Map.of("token",token,"role",role);
    }
    @DeleteMapping("/session")
    @ResponseStatus(NO_CONTENT)
    void logout(@RequestHeader("X-Studio") String token){sessions.remove(StudentAccess.hash(token));}
    @GetMapping("/staff")
    List<Map<String,Object>> staff(){return db.queryForList("SELECT username,email,role FROM studio_staff ORDER BY username");}
    record Staff(String username,String password,String email,String role){}
    @PostMapping("/staff")
    @ResponseStatus(NO_CONTENT)
    void add(@RequestBody Staff s){
        if(s.username()==null || !s.username().matches("[a-z][a-z0-9_-]{2,39}") || s.username().equals(owner) ||
           s.email()==null || !s.email().matches("[a-zA-Z0-9._+-]+@[a-zA-Z0-9.-]+[.][a-zA-Z]{2,}") ||
           s.password()==null || s.password().length()<14 || s.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72 ||
           !("SALES".equals(s.role()) || "SCHEDULE".equals(s.role()))) throw new ResponseStatusException(BAD_REQUEST);
        if(db.update("INSERT INTO studio_staff VALUES(?,?,?,?) ON CONFLICT DO NOTHING",s.username(),
            "{bcrypt}"+new BCryptPasswordEncoder(11).encode(s.password()),s.role(),s.email())==0) throw new ResponseStatusException(CONFLICT);
    }
    @DeleteMapping("/staff/{name}")
    @ResponseStatus(NO_CONTENT)
    synchronized void remove(@PathVariable String name){
        if(owner.equals(name))throw new ResponseStatusException(BAD_REQUEST);
        db.update("DELETE FROM studio_staff WHERE username=?",name);
        pending.remove(name);sessions.values().removeIf(s->s.user().equals(name));
    }
}