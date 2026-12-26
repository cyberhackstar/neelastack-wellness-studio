package com.neelastack.wellness;

import java.time.Instant;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.SimpleMailMessage;
import org.mockito.ArgumentCaptor;
import static org.mockito.Mockito.verify;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"ADMIN_PASSWORD=test-only","studio.from=studio@example.com"})
class PracticeTest {
    @MockitoBean JavaMailSender mail;
    @Test void codeIsSingleUseAndLogoutRevokesToken() {
        String address="test@example.com";
        var request=new StudentAccess.Login(address,null);
        access.code(request);
        assertThrows(ResponseStatusException.class,()->access.code(request));
        var sent=ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(sent.capture());
        var code=sent.getValue().getText().substring(13,19);
        var login=new StudentAccess.Login(address,code);
        assertThrows(ResponseStatusException.class,()->access.verify(new StudentAccess.Login(address,"000000")));
        String key=access.verify(login).get("key");
        assertEquals(address,access.student(key));
        assertThrows(ResponseStatusException.class,()->access.verify(login));
        access.logout(key);
        assertThrows(ResponseStatusException.class,()->access.student(key));
    }

    @Autowired PracticeController api;
    @Autowired StudentAccess access;
    @Autowired JdbcTemplate db;

    @BeforeEach @AfterEach void clean() {
        db.execute("TRUNCATE practice, reservation, student_session, studio_mail, login_code CASCADE");
    }

    long publish(int hours) {
        api.publish(new PracticeController.Event("Flow",Instant.now().plusSeconds(hours*3600),45,1,"https://meet.google.com/abc-defg-hij"));
        return db.queryForObject("select max(id) from practice", Long.class);
    }

    @Test void lifecycle() throws Exception {
        assertThrows(ResponseStatusException.class,()->api.dashboard("unknown"));
        for(String key:List.of("a","b","c"))
            db.update("insert into student_session values (?,?,now()+interval '1 hour')",StudentAccess.hash(key),key+"@example.com");
        long first=publish(2), second=publish(4);
        var request=new PracticeController.Booking(first,null);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->api.book("a",request).get("state"));
            var b=pool.submit(()->api.book("b",request).get("state"));
            assertNotEquals(a.get(),b.get());
            String owner=a.get().equals("booked")?"a":"b";
            String next=owner.equals("a")?"b":"a";
            assertThrows(ResponseStatusException.class,()->api.book(owner,request));
            assertThrows(ResponseStatusException.class,()->api.cancel("c",first));
            assertFalse(api.dashboard(owner).toString().contains("meet.google.com"));
            api.book("c",new PracticeController.Booking(second,null));
            var move=new PracticeController.Booking(second,first);
            assertThrows(ResponseStatusException.class,()->api.book(owner,move));
            api.cancel("c",second);
            api.book(owner,move);
            assertTrue(api.dashboard(next).toString().contains("state=booked"));
            api.close(first);
            assertTrue(api.dashboard(next).toString().contains("cancelled=true"));
            assertEquals(1,api.dates().size());
        }
    }
}
