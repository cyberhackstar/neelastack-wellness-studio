package com.neelastack.wellness;

import java.util.*;
import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import tools.jackson.databind.json.JsonMapper;

@RestController
class StudioProfile {
    @org.springframework.beans.factory.annotation.Autowired private StudioLicence licence;
    @org.springframework.beans.factory.annotation.Value("${PUBLIC_SITE_URL:}") private String origin;
    private final JdbcTemplate db;
    private final JsonMapper json;
    StudioProfile(JdbcTemplate db, JsonMapper json){ this.db=db; this.json=json; }
    record Profile(int revision, Map<String,String> fields) {}
    @GetMapping("/api/profile")
    Profile read(){
        Profile result=db.queryForObject("SELECT revision,settings::text FROM studio_profile WHERE id=1",
            (rs,n)->new Profile(rs.getInt(1),json.readValue(rs.getString(2),new tools.jackson.core.type.TypeReference<Map<String,String>>(){})));
        licence.defaults(result.fields());
        return result;
    }
    static final List<String> programmes=List.of("morning-ritual","move-with-ease","mindful-reset","personal-coaching","yoga-foundations","everyday-wellness");
    private static boolean valid(String key,String value){
        if(value==null || value.isBlank() || value.indexOf(0)>=0) return false;
        if(key.matches("forest|ivory|terra|ink|sage|sand")) return value.matches("#[0-9A-Fa-f]{6}");
        if(key.matches("privacy|terms|refunds|wellness")) return value.length()<=4000;
        if(key.equals("published") || key.equals("rewards")) return value.equals("yes");
        if(key.equals("start")){
            try {return LocalDate.parse(value).getYear()>=2026 && value.length()==10;}
            catch(DateTimeException e){return false;}
        }
        if(key.matches("am|pm")) return value.matches("([01][0-9]|2[0-3]):[0-5][0-9]");
        if(key.equals("minutes")) return value.matches("[1-9][0-9]|1[0-7][0-9]|180");
        if(key.matches("name|fullName|instructor|languages|headline|emphasis")) return value.length()<=80;
        if(key.equals("tagline")) return value.length()<=180;
        if(key.matches("monthly_(Essential|Signature|Private)"))return value.matches("[1-9][0-9]{1,5}");
        if(key.matches("features_(Essential|Signature|Private)"))return value.length()<=600;
        if(key.matches("(level|format|duration|language|schedule|unit|equipment|suits|learn|curriculum)_.+"))
            return programmes.contains(key.substring(key.indexOf('_')+1)) && value.length()<=
                (key.startsWith("learn_")||key.startsWith("curriculum_")?1000:240);
        if(key.matches("price_.+|title_.+|summary_.+|photo_.+")){
            if(!programmes.contains(key.substring(key.indexOf('_')+1))) return false;
            if(key.startsWith("price_")) return value.matches("[1-9][0-9]{1,5}");
            if(key.startsWith("title_")) return value.length()<=80;
            if(key.startsWith("summary_")) return value.length()<=300;
        }
        return key.matches("logo|hero|heroSmall|portrait|challenge|finale|photo_.+") &&
            value.length()<=500 && (value.matches("https://[a-zA-Z0-9.-]+/[a-zA-Z0-9_./?%&=+-]+") || value.matches("/api/photos/studio_[a-f0-9-]{36}[.](png|jpeg)"));
    }
    @PutMapping("/api/admin/profile")
    @Transactional
    Profile publish(@RequestBody Profile input){
        var f=input.fields();
        if(f==null || f.entrySet().stream().anyMatch(e->!valid(e.getKey(),e.getValue()))) throw new ResponseStatusException(BAD_REQUEST);
        if(f.containsKey("published") && !f.keySet().containsAll(List.of("name","fullName","instructor","privacy","terms","refunds","wellness","hero","portrait")))
            throw new ResponseStatusException(BAD_REQUEST);
        if(db.update("INSERT INTO studio_history(revision,settings) SELECT revision,settings FROM studio_profile WHERE revision=? ON CONFLICT DO NOTHING",input.revision())!=1)
            throw new ResponseStatusException(CONFLICT);
        if(db.update("UPDATE studio_profile SET revision=revision+1,settings=?::jsonb WHERE revision=?",json.writeValueAsString(f),input.revision())!=1)
            throw new ResponseStatusException(CONFLICT);
        for(String slug:programmes){
            if(f.containsKey("price_"+slug)) db.update("UPDATE product SET price=? WHERE slug=?",Integer.parseInt(f.get("price_"+slug))*100,slug);
            if(f.containsKey("title_"+slug)) db.update("UPDATE product SET name=? WHERE slug=?",f.get("title_"+slug),slug);
        }
        return read();
    }
    @GetMapping(value="/api/metadata",produces="text/html;charset=UTF-8")
    String metadata(@RequestParam(defaultValue="") String programme){
        var f=read().fields();
        String name=f.getOrDefault("fullName","AĀRA Wellness");
        String title=org.springframework.web.util.HtmlUtils.htmlEscape(f.getOrDefault("title_"+programme,f.getOrDefault("instructor","Anaya Mehra"))+" · "+name);
        String desc=org.springframework.web.util.HtmlUtils.htmlEscape(f.getOrDefault("summary_"+programme,f.getOrDefault("tagline","Guided yoga and mindfulness")));
        String image=org.springframework.web.util.HtmlUtils.htmlEscape(f.getOrDefault("photo_"+programme,f.getOrDefault("hero","/photos/hero.webp")));
        if(image.startsWith("/"))image=org.springframework.web.util.HtmlUtils.htmlEscape(origin)+image;
        String schema=json.writeValueAsString(Map.of("@context","https://schema.org","@type","WebSite","name",name))
            .replace("<","\\u003c");
        return """
            <script type="application/ld+json">%s</script>
            <title>%s</title><meta property="og:title" content="%s">
            <meta name="description" content="%s"><meta property="og:description" content="%s">
            <meta property="og:image" content="%s">
            """.formatted(schema,title,title,desc,desc,image);
    }

    @GetMapping(value="/api/app.webmanifest",produces="application/manifest+json")
    String manifest(){
        var f=read().fields();
        return json.writeValueAsString(Map.of("name",f.getOrDefault("fullName","AĀRA Wellness"),"short_name",f.getOrDefault("name","AĀRA"),
            "start_url","/","display","standalone","scope","/","background_color",f.getOrDefault("ivory","#faf8f3"),
            "theme_color",f.getOrDefault("forest","#263f35"),"icons",List.of(
                Map.of("src","/api/icon/192","sizes","192x192","type","image/png"),
                Map.of("src","/api/icon/512","sizes","512x512","type","image/png"))));
    }
    @GetMapping(value="/api/icon/{size}",produces="image/png")
    byte[] icon(@PathVariable int size) throws java.io.IOException {
        if(size!=192 && size!=512) throw new ResponseStatusException(NOT_FOUND);
        var f=read().fields();
        var image=new java.awt.image.BufferedImage(size,size,java.awt.image.BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        g.setColor(java.awt.Color.decode(f.getOrDefault("forest","#263f35")));g.fillRect(0,0,size,size);
        g.setColor(java.awt.Color.decode(f.getOrDefault("ivory","#faf8f3")));
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new java.awt.BasicStroke(size/32f));
        g.drawArc(size/5,size/3,size*3/5,size*3/5,0,180);
        g.drawLine(size/6,size*7/10,size*5/6,size*7/10);g.fillOval(size*9/20,size/5,size/10,size/10);g.dispose();
        var out=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image,"png",out);return out.toByteArray();
    }
}
