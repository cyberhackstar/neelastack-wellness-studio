package com.neelastack.wellness;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.*;
import tools.jackson.databind.json.JsonMapper;

class StudioLicenceTest {
    @TempDir Path dir;
    JsonMapper json=new JsonMapper();
    StudioLicence service(String id){
        return new StudioLicence(id,"https://lotus.example.com","teacher@example.com",dir.resolve("policy.json").toString(),json);
    }
    void write(int days,boolean suspended) throws Exception{
        Files.writeString(dir.resolve("policy.json"),json.writeValueAsString(Map.of(
            "slug","lotus","domain","lotus.example.com","email","teacher@example.com",
            "until",LocalDate.now(StudioLicence.INDIA).plusDays(days).toString(),"suspended",suspended,
            "modules",List.of("team"),"name","Lotus","instructor","Maya","color","#123456")));
    }
    @Test void identityAndExpiryAreCheckedOnEveryRequest() throws Exception{
        var studio=service("lotus");
        assertNull(studio.read());
        write(0,false);
        assertNull(service("other").read());
        assertTrue(studio.enabled("team"));
        assertFalse(studio.enabled("automation"));
        assertFalse(StudioLicence.permitted(studio.read(),"PUT","/api/admin/promotions"));
        var fields=new HashMap<String,String>();
        fields.put("instructor","Custom name");
        studio.defaults(fields);
        assertEquals("Lotus",fields.get("name"));
        assertEquals("Custom name",fields.get("instructor"));
        var request=new MockHttpServletRequest("GET","/api/profile");
        request.setServerName("another.example.com");
        var response=new MockHttpServletResponse();
        studio.doFilter(request,response,(a,b)->fail("Wrong domain reached a studio"));
        assertEquals(421,response.getStatus());
        write(-1,false);
        assertFalse(studio.read().active());
        write(2,true);
        assertFalse(studio.enabled("team"));
        for(var path:List.of("/api/registrations","/api/student/membership","/api/payments/order","/api/admin/profile"))
            assertFalse(StudioLicence.permitted(studio.read(),"POST",path));
        for(var path:List.of("/api/payments/webhook","/api/student/verify","/api/student/membership/{id}/cancel","/api/admin/orders/{order}/refund"))
            assertTrue(StudioLicence.permitted(studio.read(),"POST",path));
        write(2,false);
        assertTrue(studio.read().active());
        Files.writeString(dir.resolve("policy.json"),"{}");
        assertNull(studio.read());
    }
}
