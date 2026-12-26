package com.neelastack.wellness;

import jakarta.servlet.http.*;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;

@Configuration
class StudioActivity implements WebMvcConfigurer {
    private final JdbcTemplate db;
    StudioActivity(JdbcTemplate db){this.db=db;}
    @Override public void addInterceptors(InterceptorRegistry registry){
        registry.addInterceptor(new HandlerInterceptor(){
            @Override public void afterCompletion(HttpServletRequest req,HttpServletResponse res,Object handler,Exception error){
                if(req.getUserPrincipal()==null || req.getMethod().equals("GET") || res.getStatus()/100!=2 || error!=null)return;
                Object route=req.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                if(route==null || route.toString().endsWith("/session"))return;
                db.update("INSERT INTO studio_activity(actor,operation,resource) VALUES(?,?,?)",
                    req.getUserPrincipal().getName(),req.getMethod(),route.toString());
            }
        }).addPathPatterns("/api/admin/**");
    }
}