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

@SpringBootTest(properties={"ADMIN_PASSWORD=test-only","studio.from=studio@example.com","PUBLIC_SITE_URL=https://studio.example.invalid"})
class PracticeTest {
    @MockitoBean JavaMailSender mail;
    @Test void codeIsSingleUseAndLogoutRevokesToken() {
        String address="test@example.com";
        var request=new StudentAccess.Login(address,null);
        access.code(request);
        assertThrows(ResponseStatusException.class,()->access.code(request));
        var sent=ArgumentCaptor.forClass(SimpleMailMessage.class);
        // Scheduled receipts and reminders can run concurrently with this login.
        verify(mail,org.mockito.Mockito.atLeastOnce()).send(sent.capture());
        var loginMessages=sent.getAllValues().stream().filter(m->"Your studio sign-in code".equals(m.getSubject())
                && java.util.Arrays.equals(m.getTo(),new String[]{address})).toList();
        assertEquals(1,loginMessages.size());
        var code=loginMessages.getFirst().getText().substring(13,19);
        var login=new StudentAccess.Login(address,code);
        assertThrows(ResponseStatusException.class,()->access.verify(new StudentAccess.Login(address,"000000")));
        String key=access.verify(login).get("key");
        assertEquals(address,access.student(key));
        assertThrows(ResponseStatusException.class,()->access.verify(login));
        access.logout(key);
        assertThrows(ResponseStatusException.class,()->access.student(key));
    }

    @Test @org.springframework.transaction.annotation.Transactional
    void pushRemindersAreOptInAndDeduplicated() throws Exception {
        var gateway=org.mockito.Mockito.mock(BrowserPush.class);
        var reminders=new ClassReminders(db,access,gateway,licence);
        String url="https://fcm.googleapis.com/fcm/send/fixture";
        assertFalse(BrowserPush.allowed("https://fcm.googleapis.com@example.org/fcm/send/fixture"));
        assertFalse(BrowserPush.allowed("https://localhost/fcm/send/fixture"));
        assertFalse(BrowserPush.allowed("https://fcm.googleapis.com:8443/fcm/send/fixture"));
        org.mockito.Mockito.when(gateway.publicKey()).thenReturn("test");
        org.mockito.Mockito.when(gateway.deliver(org.mockito.ArgumentMatchers.eq(url),org.mockito.ArgumentMatchers.anyInt())).thenReturn(201);
        db.update("insert into student_session values (?,?,now()+interval '1 hour')",StudentAccess.hash("a"),"a@example.com");
        long id=publish(2);
        api.book("a",new PracticeController.Booking(id,null));
        db.update("update practice set starts=now()+interval '10 minutes' where id=?",id);
        reminders.remind();
        assertTrue(reminders.subscribe("a",new ClassReminders.Device(url,false)).get("active"));
        reminders.remind();reminders.remind();
        verify(gateway).deliver(url,600);
        reminders.disable("a");
        assertEquals(0,reminders.config("a").get("total"));
    }

    @Test void pushRequestUsesVapidWithoutStudentData() throws Exception {
        var generator=java.security.KeyPairGenerator.getInstance("EC");
        generator.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
        var pair=generator.generateKeyPair();
        byte[] pub=pair.getPublic().getEncoded();
        var key=java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(java.util.Arrays.copyOfRange(pub,pub.length-65,pub.length));
        var gateway=new BrowserPush(key,java.util.Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()),"mailto:studio@example.org");
        var request=gateway.request("https://web.push.apple.com/fixture-url",45);
        assertTrue(request.headers().firstValue("Authorization").orElseThrow().endsWith(", k="+key));
        assertEquals(0L,request.bodyPublisher().orElseThrow().contentLength());
    }

    @Autowired StudioLicence licence;
    @Autowired StudentPractice routine;
    @Test @org.springframework.transaction.annotation.Transactional
    void dailyPracticeAndReviewsBelongToTheStudent(){
        for(String k:List.of("a","b"))
            db.update("insert into student_session values (?,?,now()+interval '1 hour')",StudentAccess.hash(k),k+"@example.com");
        var today=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        routine.save("a",new StudentPractice.Plan("habit","new",10,"135"));
        routine.log("a"); routine.log("a");
        for(int n:new int[]{1,4,5,6})db.update("insert into practice_log values('a@example.com',?)",today.minusDays(n));
        var data=routine.routine("a");
        assertEquals(5,data.get("total")); assertEquals(2,data.get("streak")); assertEquals(3,data.get("best"));
        routine.journal("a",new StudentPractice.Note(today,"quiet morning"));
        routine.remove("b",today);
        assertTrue(routine.routine("a").get("notes").toString().contains("quiet morning"));
        assertEquals(List.of(),routine.routine("b").get("notes"));
        routine.remove("a",today);
        assertEquals(List.of(),routine.routine("a").get("notes"));
        long id=publish(2);
        api.book("a",new PracticeController.Booking(id,null));
        var feedback=new StudentPractice.Review(4,"Good pace");
        assertThrows(ResponseStatusException.class,()->routine.review("a",id,feedback));
        db.update("update practice set starts=now()-interval '2 hours' where id=?",id);
        db.update("update reservation set state='attended' where practice_id=?",id);
        assertThrows(ResponseStatusException.class,()->routine.review("b",id,feedback));
        routine.review("a",id,feedback); routine.review("a",id,feedback);
        assertEquals(1,((List<?>)routine.routine("a").get("reviews")).size());
    }

    @Autowired PracticeController api;
    @Autowired StudentAccess access;
    @Autowired JdbcTemplate db;

    @BeforeEach @AfterEach void clean() {
        db.execute("TRUNCATE editorial, reminder_choice, studio_pass, lesson, practice, reservation, student_session, studio_mail, login_code CASCADE");
    }

    long publish(int hours) {
        api.publish(new PracticeController.Event("Flow",Instant.now().plusSeconds(hours*3600),45,1,"https://meet.google.com/abc-defg-hij",null));
        return db.queryForObject("select max(id) from practice", Long.class);
    }

    @Test void memberAccessEndsOnExpiryOrRevocation() {
        String email="member@example.com";
        db.update("insert into student_session values (?,?,now()+interval '1 hour')",StudentAccess.hash("member"),email);
        api.lesson(new PracticeController.Lesson("yoga-foundations","Basics","https://youtu.be/sample"));
        api.lesson(new PracticeController.Lesson("mindful-reset","Breath","https://youtu.be/second"));
        var pass = new PracticeController.Pass(email,"Essential",java.time.LocalDate.now().plusDays(4));
        api.grant(pass);
        assertTrue(api.dashboard("member").get("lessons").toString().contains("Basics"));
        assertFalse(api.dashboard("member").get("lessons").toString().contains("Breath"));
        long id=db.queryForObject("SELECT id FROM lesson WHERE title='Basics'",Long.class);
        api.complete("member",id);
        assertTrue(api.dashboard("member").get("lessons").toString().contains("done=true"));
        db.update("update studio_pass set until_date=current_date-2");
        assertEquals(List.of(),api.dashboard("member").get("lessons"));
        api.grant(pass);
        api.revoke(pass);
        assertEquals(List.of(),api.dashboard("member").get("lessons"));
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

    @Autowired StudioAutomation automations;
    @Autowired RegistrationService registration;
    @Test @org.springframework.transaction.annotation.Transactional
    void sendsRequestedChallengeInvitationOnceOnly(){
        automations.configure(new StudioAutomation.Options(false,true,false));
        registration.register(new RegistrationRequest("challenge","Trial","am","Member","+919811112233","single@example.invalid",true,true));
        db.update("UPDATE registration SET followup_at=now()-interval '5 minutes' WHERE email='single@example.invalid'");
        automations.deliver();
        automations.deliver();
        var sent=ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail,org.mockito.Mockito.atLeastOnce()).send(sent.capture());
        assertEquals(1,sent.getAllValues().stream().filter(m->"Your next practice".equals(m.getSubject())
            && java.util.Arrays.equals(m.getTo(),new String[]{"single@example.invalid"})).count());
    }
    @Test void manualPassKeepsUnusedDays(){
        var today=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        var pass=new PracticeController.Pass("freeze@example.com","Signature",today.plusDays(5));
        api.grant(pass);
        api.freeze(pass,"freeze");
        assertEquals(0,db.queryForObject("SELECT count(*) FROM current_members WHERE email=?",Integer.class,pass.email()));
        assertThrows(ResponseStatusException.class,()->api.grant(pass));
        db.update("UPDATE studio_pass SET frozen_on=frozen_on-3");
        api.freeze(pass,"resume");
        assertEquals(today.plusDays(8),db.queryForObject("SELECT expiry FROM current_members WHERE email=?",java.time.LocalDate.class,pass.email()));
        assertThrows(ResponseStatusException.class,()->api.freeze(pass,"resume"));
    }
    @Test void prepaidCreditsAreSingleUseAndReleasedOnCancellation() {
        String email="buyer@example.com";
        db.update("insert into student_session values (?,?,now()+interval '1 hour')",StudentAccess.hash("buyer"),email);
        for(int hour:List.of(2,4)) api.publish(new PracticeController.Event("Coaching",Instant.now().plusSeconds(hour*3600),60,1,
            "https://meet.google.com/abc-defg-hij",email,true));
        var ids=db.queryForList("select id from practice order by id",Long.class);
        var first=new PracticeController.Booking(ids.get(0),null);
        var second=new PracticeController.Booking(ids.get(1),null);
        assertThrows(ResponseStatusException.class,()->api.book("buyer",first));
        db.update("INSERT INTO payment_order(order_id,slug,amount,name,phone,email,status) VALUES ('order_coach','personal-coaching',199900,'Coach','123',?,'paid')",email);
        try{
            assertEquals("booked",api.book("buyer",first).get("state"));
            assertThrows(ResponseStatusException.class,()->api.book("buyer",second));
            api.cancel("buyer",ids.get(0));
            assertEquals("booked",api.book("buyer",second).get("state"));
        }finally{
            db.update("DELETE FROM reservation WHERE email=?",email);
            db.update("DELETE FROM payment_order WHERE order_id='order_coach'");
        }
    }

    @Test void onlyInvitedStudentCanBookAndTeacherCannotOverlap() {
        for(String key:List.of("a","b")) db.update("insert into student_session values (?,?,now()+interval '1 hour')",
            StudentAccess.hash(key),key+"@example.com");
        api.publish(new PracticeController.Event("Coaching",Instant.now().plusSeconds(7200),60,8,
            "https://meet.google.com/abc-defg-hij","a@example.com"));
        long id=db.queryForObject("select max(id) from practice", Long.class);
        assertTrue(api.dates().isEmpty());
        assertFalse(api.dashboard("b").toString().contains("Coaching"));
        assertTrue(api.dashboard("a").toString().contains("Coaching"));
        assertThrows(ResponseStatusException.class,()->api.book("b",new PracticeController.Booking(id,null)));
        assertThrows(ResponseStatusException.class,()->publish(2));
        assertEquals("booked",api.book("a",new PracticeController.Booking(id,null)).get("state"));
    }

    @Test void playbackRechecksMembership(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var media=new PrivateMedia(access,db,dir.toString());
        java.nio.file.Files.writeString(dir.resolve("sample.mp4"),"sample");
        String email="video@example.com";
        db.update("insert into student_session values (?,?,now()+interval '1 hour')",StudentAccess.hash("token"),email);
        api.lesson(new PracticeController.Lesson("mindful-reset","Private","private:sample.mp4"));
        long id=db.queryForObject("SELECT id FROM lesson",Long.class);
        assertThrows(ResponseStatusException.class,()->media.ticket("token",id));
        var pass=new PracticeController.Pass(email,"Signature",java.time.LocalDate.now().plusDays(2));
        api.grant(pass);
        String secret=media.ticket("token",id).getHeaders().getFirst("Set-Cookie").split(";")[0].split("=")[1];
        assertTrue(media.video(secret,id).getBody().exists());
        api.revoke(pass);
        assertThrows(ResponseStatusException.class,()->media.video(secret,id));
    }

    @Autowired StudioTools tools;
    @Autowired WhatsApp reminders;
    @Test void unpublishedContentIsPrivateAndRemindersRequireApproval() {
        tools.save(0,new StudioTools.Block("faq","Question","Answer",1,false));
        assertTrue(tools.publicBlocks().isEmpty());
        long item=db.queryForObject("SELECT id FROM editorial",Long.class);
        tools.save(item,new StudioTools.Block("faq","Question","Answer",1,true));
        assertEquals(1,tools.publicBlocks().size());
        assertTrue(tools.tools().containsKey("stats"));
        String email="invite@example.com";
        db.update("insert into student_session values (?,?,now()+interval '1 hour')",StudentAccess.hash("key"),email);
        long id=publish(1);
        api.book("key",new PracticeController.Booking(id,null));
        db.update("UPDATE practice SET starts=now()+interval '18 minutes'");
        db.update("INSERT INTO reminder_choice(email,phone) VALUES (?,?)",email,"919000000000");
        assertTrue(reminders.due().isEmpty());
        String requested=db.queryForObject("SELECT requested::text FROM reminder_choice",String.class);
        reminders.approve(new WhatsApp.Approval(email,"919000000000",requested));
        assertEquals(1,reminders.due().size());
        reminders.stop("key");
        assertTrue(reminders.due().isEmpty());
    }
}
