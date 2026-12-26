package com.neelastack.wellness;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.*;
import tools.jackson.databind.json.JsonMapper;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class StudioLicence extends OncePerRequestFilter implements WebMvcConfigurer {
    static final Set<String> ALL=Set.of("team","automation","promotions","push");
    static final ZoneId INDIA=ZoneId.of("Asia/Kolkata");
    record Policy(String slug,String domain,String email,String name,String instructor,String color,
                  LocalDate until,Boolean suspended,Set<String> modules){
        boolean active(){return !suspended && !until.isBefore(LocalDate.now(INDIA));}
        boolean allows(String module){return active() && modules.contains(module);}
    }
    @Value("${MANAGED_STAGE:production}") String stage="production";
    @Value("${MANAGED_DOMAIN:}") String boundDomain="";
    @Value("${RAZORPAY_KEY_ID:}") String paymentKey="";
    private final String slug,origin,email;
    private final Path file;
    private final JsonMapper json;
    StudioLicence(@Value("${MANAGED_STUDIO:}") String slug,@Value("${PUBLIC_SITE_URL:}") String origin,
                  @Value("${ADMIN_EMAIL:}") String email,@Value("${studio.policy-file:/licence/policy.json}") String file,
                  JsonMapper json){
        this.slug=slug;this.origin=origin;this.email=email;this.file=Path.of(file);this.json=json;
    }
    private static final Policy LEGACY=new Policy("","","","","","",LocalDate.MAX,false,ALL);
    Policy read(){
        if(slug.isEmpty())return LEGACY;
        try{
            var root=json.readTree(Files.readString(file));
            var modules=new TreeSet<String>();
            if(!root.path("modules").isArray() || !root.path("suspended").isBoolean())return null;
            for(var item:root.path("modules"))modules.add(item.asString());
            var policy=new Policy(root.get("slug").asString(),root.get("domain").asString(),root.get("email").asString(),
                root.get("name").asString(),root.get("instructor").asString(),root.get("color").asString(),
                LocalDate.parse(root.get("until").asString()),root.get("suspended").asBoolean(),Set.copyOf(modules));
            if(!stage.equals(root.path("stage").asString("production")))return null;
            if("uat".equals(stage)){
                if(!origin.isEmpty() || !boundDomain.equals(policy.domain()) || !email.equals("member@example.invalid") ||
                   !(paymentKey.isEmpty() || paymentKey.startsWith("rzp_test_")))return null;
            }else if(!"production".equals(stage) || !origin.equals("https://"+policy.domain()))return null;
            return slug.equals(policy.slug()) &&
                !email.isBlank() && email.equalsIgnoreCase(policy.email()) && ALL.containsAll(modules)?policy:null;
        }catch(IOException | RuntimeException e){return null;}
    }
    boolean enabled(String module){
        var p=read();
        return p!=null && p.allows(module);
    }
    void defaults(Map<String,String> fields){
        var p=read();
        if(p==null || p==LEGACY)return;
        fields.putIfAbsent("fullName",p.name());
        fields.putIfAbsent("name",p.name());
        fields.putIfAbsent("instructor",p.instructor());
        fields.putIfAbsent("forest",p.color());
    }
    @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)
            throws ServletException,IOException{
        var p=read();
        if(p==null){res.setStatus(503);return;}
        if(p!=LEGACY && !p.domain().equalsIgnoreCase(req.getServerName())){res.setStatus(421);return;}
        req.setAttribute("studio.policy",p);
        if(p!=LEGACY)res.setHeader("X-Studio-Stage",stage);
        res.setHeader("X-Studio-Status",p.active()?"active":"restricted");
        res.setHeader("X-Studio-Modules",p.active()&&!p.modules().isEmpty()?String.join(",",p.modules()):"none");
        chain.doFilter(req,res);
    }
    static boolean permitted(Policy p,String method,String path){
        boolean write=!Set.of("GET","HEAD","OPTIONS").contains(method);
        if(!p.active() && write){
            if(path.startsWith("/api/admin/") && !path.equals("/api/admin/session") &&
                !path.startsWith("/api/admin/orders/") && !path.startsWith("/api/admin/cancel/") &&
                !path.startsWith("/api/admin/attend/"))return false;
            if(Set.of("/api/registrations","/api/payments/order","/api/payments/quote","/api/student/membership",
                      "/api/student/book").contains(path) || path.startsWith("/api/student/recover/") ||
               (path.startsWith("/api/student/membership/") && !path.endsWith("/cancel") && !path.endsWith("/pause")))return false;
        }
        if(path.startsWith("/api/admin/staff"))return p.allows("team");
        if(path.equals("/api/admin/promotions"))return p.allows("promotions");
        if(path.equals("/api/admin/followups"))return p.allows("automation");
        if(path.equals("/api/student/push") && method.equals("PUT"))return p.allows("push");
        return true;
    }
    @Override public void addInterceptors(InterceptorRegistry registry){
        registry.addInterceptor(new org.springframework.web.servlet.HandlerInterceptor(){
            @Override public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler){
                Policy p=(Policy)req.getAttribute("studio.policy");
                String mapped=(String)req.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                if(mapped!=null && mapped.endsWith("/{operation:pause|resume}") &&
                   req.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?,?> params &&
                   "pause".equals(params.get("operation")))mapped="/api/student/membership/id/pause";
                if(p==null || mapped==null || !permitted(p,req.getMethod(),mapped)){
                    res.setStatus(403);return false;
                }
                return true;
            }
        }).addPathPatterns("/api/**");
    }
}
