package vn.edu.uet.cinema.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import vn.edu.uet.cinema.business.security.*;
import vn.edu.uet.cinema.persistence.security.VerificationOutbox;
import vn.edu.uet.cinema.config.VerificationMailConfig.MemoryMailSender;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import vn.edu.uet.cinema.TestcontainersConfiguration;
import vn.edu.uet.cinema.business.auditorium.AuditoriumService;
import vn.edu.uet.cinema.business.cinema.CinemaService;
import vn.edu.uet.cinema.business.movie.AgeRating;
import vn.edu.uet.cinema.business.movie.MovieService;
import vn.edu.uet.cinema.business.showtime.ShowtimeService;

/** C acceptance runs in normal verify with all security controls enabled. */
@SpringBootTest(properties={"app.security.rate.enabled=true", "app.security.hold.quota-enabled=true", "app.security.hold.verification-required=true"})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, Phase2CSecurityAcceptanceTest.TimeConfig.class})
class Phase2CSecurityAcceptanceTest {

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired EmailVerification verification;
    @Autowired RequestLimiter limiter;
    @Autowired VerificationOutbox outbox;
    @Autowired VerificationMailSender mailSender;
    @Autowired MutableClock clock;
    @Autowired vn.edu.uet.cinema.business.booking.BookingService bookings;
    private String lastEmail;
    private MemoryMailSender mailbox() { return (MemoryMailSender)mailSender; }
    @BeforeEach
    void resetWindows() {
        jdbc.update("delete from api_rate_bucket");
        clock.now=Instant.parse("2026-12-10T09:00:00Z");
        mailbox().clear();
    }
    @org.springframework.boot.test.context.TestConfiguration
    static class TimeConfig {
        @org.springframework.context.annotation.Bean @org.springframework.context.annotation.Primary
        MutableClock acceptanceClock() { return new MutableClock(); }
    }
    static class MutableClock extends java.time.Clock {
        volatile Instant now=Instant.parse("2026-12-10T09:00:00Z");
        public java.time.ZoneId getZone() { return java.time.ZoneOffset.UTC; }
        public java.time.Clock withZone(java.time.ZoneId zone) { return this; }
        public Instant instant() { return now; }
        void advance(long seconds) { now=now.plusSeconds(seconds); }
    }
	@Autowired MockMvc mvc;
	@Autowired CinemaService cinemas;
	@Autowired AuditoriumService auditoriums;
	@Autowired MovieService movies;
	@Autowired ShowtimeService showtimes;

	@Test
	void ct01SixthLoginForNormalizedEmailIsRateLimited() throws Exception {
		String email = "ct-email-" + UUID.randomUUID() + "@example.com";
		for (int i = 0; i < 5; i++) {
			login(email, "192.0.2.10").andExpect(status().isUnauthorized());
		}
		login(email.toUpperCase(java.util.Locale.ROOT), "192.0.2.10")
			.andExpect(status().isTooManyRequests())
			.andExpect(header().string("Retry-After", org.hamcrest.Matchers.matchesPattern("[1-9][0-9]*")))
			.andExpect(jsonPath("$.code").value("RATE_LIMITED"));
	}

	@Test
	void ct01TwentyFirstLoginFromSameIpIsRateLimited() throws Exception {
		for (int i = 0; i < 20; i++) {
			login("ct-ip-" + UUID.randomUUID() + "@example.com", "192.0.2.11")
				.andExpect(status().isUnauthorized());
		}
		login("ct-ip-" + UUID.randomUUID() + "@example.com", "192.0.2.11")
			.andExpect(status().isTooManyRequests())
			.andExpect(header().exists("Retry-After"))
			.andExpect(jsonPath("$.code").value("RATE_LIMITED"));
	}

	@Test
	void ct04FourthHoldAfterThreeAbandonsExceedsQuota() throws Exception {
		String token = verifiedCustomer();
		String body = bookingBody();
		for (int i = 0; i < 3; i++) {
			String response = hold(token, body).andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
			String id = JsonPath.read(response, "$.id");
			mvc.perform(delete("/api/bookings/" + id).header("Authorization", "Bearer " + token))
				.andExpect(status().isNoContent());
		}
		hold(token, body).andExpect(status().isTooManyRequests())
			.andExpect(header().exists("Retry-After"))
			.andExpect(jsonPath("$.code").value("HOLD_QUOTA_EXCEEDED"));
	}

	@Test
	void ct06UnverifiedCustomerCannotCreateHold() throws Exception {
		hold(customer(), bookingBody()).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));
	}

	@Test
	void ct07InvalidVerificationTokenIsBadRequest() throws Exception {
		mvc.perform(post("/api/auth/email-verification").contentType(MediaType.APPLICATION_JSON)
			.content("{\"token\":\"invalid-test-token\"}"))
			.andExpect(status().isBadRequest());
	}



    @Test
    void ct03BoundedSharedStoreDoesNotEvictAnActiveBucket() {
        var tx=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(jdbc.getDataSource()));
        var first=new vn.edu.uet.cinema.persistence.security.JdbcRequestLimiter(jdbc,tx,clock,true,5,20,10,60,3,2,
            java.time.Duration.ofMinutes(5),java.time.Duration.ofMinutes(1),java.time.Duration.ofHours(1));
        var second=new vn.edu.uet.cinema.persistence.security.JdbcRequestLimiter(jdbc,tx,clock,true,5,20,10,60,3,2,
            java.time.Duration.ofMinutes(5),java.time.Duration.ofMinutes(1),java.time.Duration.ofHours(1));
        for(int i=0;i<5;i++) first.login("shared@example.com","192.0.2.40");
        assertThatThrownBy(()->second.login("shared@example.com","192.0.2.40")).isInstanceOf(RateLimitException.class);
        assertThatThrownBy(()->second.login("new@example.com","192.0.2.41")).isInstanceOf(RateLimitException.class);
        assertThat(jdbc.queryForObject("select count(*) from api_rate_bucket",Integer.class)).isEqualTo(2);
        clock.advance(300);second.login("new@example.com","192.0.2.41");
        assertThat(jdbc.queryForObject("select count(*) from api_rate_bucket",Integer.class)).isEqualTo(2);
    }
    private vn.edu.uet.cinema.persistence.security.JdbcRequestLimiter cappedLimiter(int capacity) {
        var tx = new org.springframework.transaction.support.TransactionTemplate(
            new org.springframework.jdbc.datasource.DataSourceTransactionManager(jdbc.getDataSource()));
        return new vn.edu.uet.cinema.persistence.security.JdbcRequestLimiter(jdbc, tx, clock, true,
            5, 20, 10, 60, 3, capacity, java.time.Duration.ofMinutes(5),
            java.time.Duration.ofMinutes(1), java.time.Duration.ofHours(1));
    }

    @Test
    void disjointExistingWindowsProceedWhileAnotherAccountAndIpAreLocked() {
        var local = cappedLimiter(4);
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        local.booking(a, "192.0.2.71");
        local.booking(b, "192.0.2.72");
        var tx = new org.springframework.transaction.support.TransactionTemplate(
            new org.springframework.jdbc.datasource.DataSourceTransactionManager(jdbc.getDataSource()));
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            tx.executeWithoutResult(status -> {
                local.booking(a, "192.0.2.71");
                var independent = pool.submit(() -> local.booking(b, "192.0.2.72"));
                assertThatCode(() -> independent.get(5, java.util.concurrent.TimeUnit.SECONDS))
                    .doesNotThrowAnyException();
            });
        }
        assertThat(jdbc.queryForObject("select used from api_rate_capacity", Long.class)).isEqualTo(4);
    }

    @Test
    void concurrentNewWindowsCannotOverrunTheCapOrLeavePartialCharges() throws Exception {
        var local = cappedLimiter(4);
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(8)) {
            var jobs = new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
            for (int i=1; i<=8; i++) {
                String ip="192.0.2."+i;
                jobs.add(pool.submit(() -> {
                    start.await();
                    try { local.booking(UUID.randomUUID(), ip); return true; }
                    catch (RateLimitException denied) { return false; }
                }));
            }
            start.countDown();
            int passed=0;
            for (var job:jobs) if (job.get(10, java.util.concurrent.TimeUnit.SECONDS)) passed++;
            assertThat(passed).isEqualTo(2);
        }
        assertThat(jdbc.queryForObject("select count(*) from api_rate_bucket", Long.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("select used from api_rate_capacity", Long.class)).isEqualTo(4);
        clock.advance(60);
        local.cleanup();
        assertThat(jdbc.queryForObject("select used from api_rate_capacity", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from api_rate_bucket", Long.class)).isZero();
    }

    @Test
    void rejectedNewKeyDoesNotSpendTheOtherKeysLastSlot() {
        var local=cappedLimiter(2);
        UUID user=UUID.randomUUID();
        for(int i=0;i<9;i++) local.booking(user,"192.0.2.7");
        assertThatThrownBy(() -> local.booking(user,"192.0.2.8")).isInstanceOf(RateLimitException.class);
        local.booking(user,"192.0.2.7");
        assertThatThrownBy(() -> local.booking(user,"192.0.2.7")).isInstanceOf(RateLimitException.class);
        assertThat(jdbc.queryForObject("select used from api_rate_capacity", Long.class)).isEqualTo(2);
    }

    @Test
    void ct05DatabaseFailureRollsBackBothBookingAndQuotaHistory() throws Exception {
        String jwt=verifiedCustomer(),body=bookingBody();UUID account=accountId(jwt);
        UUID showtime=UUID.fromString(JsonPath.read(body,"$.showtimeId"));
        String seat=JsonPath.read(body,"$.seatIds[0]");
        var manager=new org.springframework.orm.jpa.JpaTransactionManager(entityManagerFactory);
        var tx=new org.springframework.transaction.support.TransactionTemplate(manager);
        assertThatThrownBy(()->tx.execute(status->{
            bookings.book(account,showtime,List.of(UUID.fromString(seat)),clock.instant());
            jdbc.execute("select 1/0");return null;
        })).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(jdbc.queryForObject("select count(*) from hold_created where account_id=?",Integer.class,account)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from booking where customer_id=?",Integer.class,account)).isZero();
        hold(jwt,body).andExpect(status().isCreated());
    }
    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;

    @Test
    void ct08MigrationFromV9PreservesLegacyAccountAndBooking() {
        var source=jdbc.getDataSource();String schema="c_legacy_upgrade";
        org.flywaydb.core.Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).target("9").load().migrate();
        UUID account=UUID.randomUUID(),cinema=UUID.randomUUID(),hall=UUID.randomUUID(),movie=UUID.randomUUID(),show=UUID.randomUUID(),booking=UUID.randomUUID();
        jdbc.update("insert into c_legacy_upgrade.account(id,email,password_hash,full_name,role) values(?,?,?,'Legacy','CUSTOMER')",account,"legacy@example.com","legacy-hash");
        jdbc.update("insert into c_legacy_upgrade.cinema values(?,'Legacy','Address')",cinema);
        jdbc.update("insert into c_legacy_upgrade.auditorium(id,cinema_id,name,rows,seats_per_row) values(?,?,'Hall',1,1)",hall,cinema);
        jdbc.update("insert into c_legacy_upgrade.movie values(?,'Legacy','Description',90,'Drama','P','2026-09-01','poster')",movie);
        jdbc.update("insert into c_legacy_upgrade.showtime(id,movie_id,auditorium_id,starts_at,ends_at,base_price) values(?,?,?,now()+interval '1 day',now()+interval '1 day 90 minutes',100000)",show,movie,hall);
        jdbc.update("insert into c_legacy_upgrade.booking(id,customer_id,showtime_id,status,created_at,expires_at) values(?,?,?,'PENDING',now(),now()+interval '10 minutes')",booking,account,show);
        org.flywaydb.core.Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).load().migrate();
        assertThat(jdbc.queryForObject("select email_verified_at is null from c_legacy_upgrade.account where id=?",Boolean.class,account)).isTrue();
        assertThat(jdbc.queryForObject("select status from c_legacy_upgrade.booking where id=?",String.class,booking)).isEqualTo("PENDING");
        // Published V10 backfills historical bookings; an upgrade must preserve that history.
        assertThat(jdbc.queryForObject("select count(*) from c_legacy_upgrade.hold_created where booking_id=? and account_id=?",Integer.class,booking,account)).isEqualTo(1);
    }

    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void ct07VerificationDoesNotLogRawToken(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        customer();String token=deliveredToken();verification.verify(token);
        assertThat(output.getAll()).doesNotContain(token);
    }
    @Test
    void ct08UnverifiedLegacyCustomerCanAbandonAnExistingHold() throws Exception {
        String jwt=verifiedCustomer(),id=holdId(jwt,bookingBody());UUID account=accountId(jwt);
        jdbc.update("update account set email_verified_at=null where id=?",account);
        abandon(jwt,id);
        assertThat(jdbc.queryForObject("select count(*) from hold_created where account_id=?",Integer.class,account)).isEqualTo(1);
    }

    private String verifiedCustomer() throws Exception {
        String jwt=customer();outbox.dispatch();
        String token=mailbox().tokenFor(lastEmail);assertThat(token).isNotNull();
        verification.verify(token);return jwt;
    }
    private UUID accountId(String jwt) throws Exception {
        return UUID.fromString(JsonPath.read(mvc.perform(get("/api/me").header("Authorization","Bearer "+jwt))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),"$.id"));
    }
    private String holdId(String jwt,String body) throws Exception {
        return JsonPath.read(hold(jwt,body).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),"$.id");
    }
    private void abandon(String jwt,String id) throws Exception {
        mvc.perform(delete("/api/bookings/"+id).header("Authorization","Bearer "+jwt)).andExpect(status().isNoContent());
    }
    private String deliveredToken() { outbox.dispatch();String token=mailbox().tokenFor(lastEmail);assertThat(token).isNotNull();return token; }

    @Test
    void ct01LoginRecoversAtExactSlidingWindowAndKeepsGenericFailure() throws Exception {
        String jwt=customer();
        String email=lastEmail;
        for(int i=0;i<4;i++) login(email,"192.0.2.12").andExpect(status().isUnauthorized());
        login(email,"192.0.2.13").andExpect(status().isTooManyRequests())
            .andExpect(header().string("Retry-After","300")).andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
        clock.advance(300);
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\""+email+"\",\"password\":\"password123\"}"))
            .andExpect(status().isOk());
        assertThat(jwt).isNotBlank();
    }
    @Test
    void ct01RetryAfterWaitsForEveryBlockingBucket() {
        for(int i=0;i<20;i++) limiter.login("unknown-"+i+"@example.com","192.0.2.14");
        clock.advance(60);
        for(int i=0;i<5;i++) limiter.login("target@example.com","192.0.2.15");
        assertThatThrownBy(()->limiter.login("target@example.com","192.0.2.14"))
            .isInstanceOfSatisfying(RateLimitException.class,e->assertThat(e.retryAfter()).isEqualTo(300));
    }
    @Test
    void ct02BookingAccountLimitIgnoresSpoofedForwardedHeaders() throws Exception {
        String jwt=verifiedCustomer(),body=bookingBody();
        hold(jwt,body).andExpect(status().isCreated());
        for(int i=1;i<10;i++) hold(jwt,body).andExpect(status().isConflict());
        mvc.perform(post("/api/bookings").header("Authorization","Bearer "+jwt)
            .header("X-Forwarded-For","198.51.100.9").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"))
            .andExpect(header().string("Retry-After","60"));
        clock.advance(60);
        hold(jwt,body).andExpect(status().isConflict()); // Limiter released; existing Hold still applies.
        hold(verifiedCustomer(),bookingBody()).andExpect(status().isCreated());
    }
    @Test
    void ct02SharedIpAndIndependentCustomerLimitsAreSeparate() {
        for(int i=0;i<60;i++) limiter.booking(UUID.randomUUID(),"192.0.2.20");
        UUID fresh=UUID.randomUUID();
        assertThatThrownBy(()->limiter.booking(fresh,"192.0.2.20")).isInstanceOf(RateLimitException.class);
        limiter.booking(fresh,"192.0.2.21");
    }
    @Test
    void ct03LastRequestSlotIsAtomicAndBucketsAreIndependent() throws Exception {
        UUID account=UUID.randomUUID();
        for(int i=0;i<9;i++) limiter.booking(account,"192.0.2.30");
        var start=new java.util.concurrent.CountDownLatch(1);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(8)) {
            var jobs=new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
            for(int i=0;i<8;i++) jobs.add(pool.submit(()->{start.await();try{limiter.booking(account,"192.0.2.30");return true;}catch(RateLimitException e){return false;}}));
            start.countDown();int passed=0;for(var job:jobs) if(job.get(20,java.util.concurrent.TimeUnit.SECONDS)) passed++;
            assertThat(passed).isEqualTo(1);
        }
        limiter.login("independent@example.com","192.0.2.30");limiter.resend(account);
    }
    @Test
    void ct04QuotaRecoversAtExactWindowAndHistorySurvivesDelete() throws Exception {
        String jwt=verifiedCustomer(),body=bookingBody();UUID account=accountId(jwt);
        for(int i=0;i<3;i++) abandon(jwt,holdId(jwt,body));
        assertThat(jdbc.queryForObject("select count(*) from hold_created where account_id=?",Integer.class,account)).isEqualTo(3);
        hold(jwt,body).andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After","1800"));
        clock.advance(1800);
        hold(jwt,body).andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("select count(*) from hold_created where account_id=?",Integer.class,account)).isEqualTo(1);
    }
    @Test
    void ct05QuotaRollbackDoesNotConsumeTheLastSlot() throws Exception {
        String owner=verifiedCustomer(),loser=verifiedCustomer(),body=bookingBody();
        hold(owner,body).andExpect(status().isCreated());
        UUID account=accountId(loser);
        hold(loser,body).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from hold_created where account_id=?",Integer.class,account)).isZero();
        hold(loser,bookingBody()).andExpect(status().isCreated());
    }
    @Test
    void ct05ConcurrentLastQuotaSlotProducesOneHoldAndOneHistoryEntry() throws Exception {
        String jwt=verifiedCustomer(),body=bookingBody();UUID account=accountId(jwt);
        for(int i=0;i<2;i++) abandon(jwt,holdId(jwt,body));
        UUID showtime=UUID.fromString(JsonPath.read(body,"$.showtimeId"));
        String seat=JsonPath.read(body,"$.seatIds[0]");
        var start=new java.util.concurrent.CountDownLatch(1);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var jobs=new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
            for(int i=0;i<2;i++) jobs.add(pool.submit(()->{start.await();try{
                bookings.book(account,showtime,List.of(UUID.fromString(seat)),clock.instant());return true;
            }catch(vn.edu.uet.cinema.business.ConflictException|RateLimitException e){return false;}}));
            start.countDown();int passed=0;for(var job:jobs) if(job.get(20,java.util.concurrent.TimeUnit.SECONDS)) passed++;
            assertThat(passed).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("select count(*) from hold_created where account_id=?",Integer.class,account)).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from booking where customer_id=? and status='PENDING'",Integer.class,account)).isEqualTo(1);
    }
    @Test
    void ct06VerifyEmailThenUseTheSameJwtAndExposeState() throws Exception {
        String jwt=customer(),body=bookingBody();
        mvc.perform(get("/api/me").header("Authorization","Bearer "+jwt)).andExpect(jsonPath("$.emailVerifiedAt").isEmpty()).andExpect(jsonPath("$.emailVerified").value(false));
        hold(jwt,body).andExpect(status().isForbidden());
        String token=deliveredToken();
        mvc.perform(post("/api/auth/email-verification").contentType(MediaType.APPLICATION_JSON).content("{\"token\":\""+token+"\"}"))
            .andExpect(status().isNoContent());
        mvc.perform(get("/api/me").header("Authorization","Bearer "+jwt)).andExpect(jsonPath("$.emailVerifiedAt").isNotEmpty()).andExpect(jsonPath("$.emailVerified").value(true));
        hold(jwt,body).andExpect(status().isCreated());
        assertThatThrownBy(()->verification.verify(token)).isInstanceOf(InvalidVerificationException.class);
    }
    @Test
    void ct07ExpiredRotatedAndReusedTokensHaveOneGenericResponse() throws Exception {
        String jwt=customer(),old=deliveredToken();
        mvc.perform(post("/api/me/email-verification/resend").header("Authorization","Bearer "+jwt)).andExpect(status().isAccepted());
        String fresh=deliveredToken();assertThat(fresh).isNotEqualTo(old);
        String bad=verifyFailure("not-a-token"),rotated=verifyFailure(old);
        assertThat(JsonPath.<String>read(rotated,"$.detail")).isEqualTo(JsonPath.<String>read(bad,"$.detail"));
        clock.advance(1800);
        assertThat(JsonPath.<String>read(verifyFailure(fresh),"$.detail")).isEqualTo(JsonPath.<String>read(bad,"$.detail"));
    }
    @Autowired vn.edu.uet.cinema.persistence.payment.gateway.fake.FakePaymentAdapter paymentGateway;
    @Autowired vn.edu.uet.cinema.business.payment.RefundService refunds;

    @Test
    void integratedVerifiedHoldCheckoutWebhookCancellationAndRefundPreserveQuotaHistory() throws Exception {
        String jwt=verifiedCustomer(), body=bookingBody();
        String id=holdId(jwt,body);
        UUID bookingId=UUID.fromString(id);
        UUID showtimeId=UUID.fromString(JsonPath.read(body,"$.showtimeId"));
        String checkout=mvc.perform(post("/api/bookings/"+id+"/payment")
                .header("Authorization","Bearer "+jwt))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.paymentStatus").value("PENDING"))
            .andReturn().getResponse().getContentAsString();
        String merchant=JsonPath.read(checkout,"$.merchantReference");
        String event=UUID.randomUUID().toString();
        byte[] payload=("{\"eventId\":\"%s\",\"merchantReference\":\"%s\",\"providerTransactionId\":\"%s\","
            +"\"status\":\"SUCCEEDED\",\"amount\":100000,\"currency\":\"VND\"}")
            .formatted(event,merchant,UUID.randomUUID()).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for(int i=0;i<2;i++) {
            mvc.perform(post("/api/payments/webhook/fake")
                    .header(vn.edu.uet.cinema.persistence.payment.gateway.fake.FakePaymentAdapter.SIGNATURE_HEADER,
                        paymentGateway.signWebhookPayload(payload))
                    .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isOk());
        }
        mvc.perform(get("/api/showtimes/"+showtimeId+"/seats"))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("SOLD"));
        showtimes.cancel(showtimeId,vn.edu.uet.cinema.business.showtime.CancellationReason.EMERGENCY,null,clock.instant());
        refunds.processPendingBatch(10,clock.instant().plusSeconds(1));
        refunds.processPendingBatch(10,clock.instant().plusSeconds(5));
        mvc.perform(get("/api/bookings/"+id+"/payment").header("Authorization","Bearer "+jwt))
            .andExpect(status().isOk()).andExpect(jsonPath("$.bookingStatus").value("CANCELLED"))
            .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
            .andExpect(jsonPath("$.refund.status").value("SUCCEEDED"));
        assertThat(jdbc.queryForObject("select count(*) from refund_request where booking_id=?",Integer.class,bookingId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from booked_seat where booking_id=?",Integer.class,bookingId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from booking_item where booking_id=?",Integer.class,bookingId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from hold_created where booking_id=?",Integer.class,bookingId)).isEqualTo(1);
    }
    private String verifyFailure(String token) throws Exception {
        return mvc.perform(post("/api/auth/email-verification").contentType(MediaType.APPLICATION_JSON).content("{\"token\":\""+token+"\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_VERIFICATION_TOKEN"))
            .andReturn().getResponse().getContentAsString();
    }
    @Test
    void ct07OnlyOneConcurrentTokenConsumptionSucceeds() throws Exception {
        customer();String token=deliveredToken();
        var start=new java.util.concurrent.CountDownLatch(1);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var jobs=new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
            for(int i=0;i<2;i++) jobs.add(pool.submit(()->{start.await();try{verification.verify(token);return true;}catch(InvalidVerificationException e){return false;}}));
            start.countDown();int passed=0;for(var job:jobs) if(job.get(20,java.util.concurrent.TimeUnit.SECONDS)) passed++;
            assertThat(passed).isEqualTo(1);
        }
    }
    @Test
    void ct07ResendIsLimitedAndAlreadyVerifiedIsIdempotent() throws Exception {
        String jwt=verifiedCustomer();
        for(int i=0;i<3;i++) mvc.perform(post("/api/me/email-verification/resend").header("Authorization","Bearer "+jwt)).andExpect(status().isAccepted());
        mvc.perform(post("/api/me/email-verification/resend").header("Authorization","Bearer "+jwt))
            .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After","3600"));
        assertThat(jdbc.queryForObject("select count(*) from verification_outbox where account_id=?",Integer.class,accountId(jwt))).isZero();
        clock.advance(3600);
        mvc.perform(post("/api/me/email-verification/resend").header("Authorization","Bearer "+jwt)).andExpect(status().isAccepted());
        mvc.perform(post("/api/me/email-verification/resend")).andExpect(status().isUnauthorized());
    }
    @Test
    void ct08UnverifiedLegacyCustomerCanReadAndPayOldHoldButCannotCreateNewOne() throws Exception {
        String jwt=verifiedCustomer(),body=bookingBody();String id=holdId(jwt,body);UUID account=accountId(jwt);
        jdbc.update("update account set email_verified_at=null where id=?",account);
        hold(jwt,bookingBody()).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));
        mvc.perform(get("/api/bookings/"+id).header("Authorization","Bearer "+jwt)).andExpect(status().isOk());
        mvc.perform(post("/api/bookings/"+id+"/payment").header("Authorization","Bearer "+jwt)).andExpect(status().isCreated());
    }
    @Test
    void ct07RegistrationOutboxIsEncryptedAndRecoversAfterSenderFailure() throws Exception {
        String jwt=customer();UUID account=accountId(jwt);
        String encrypted=jdbc.queryForObject("select payload from verification_outbox where account_id=?",String.class,account);
        var tx=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(jdbc.getDataSource()));
        var cipher=new vn.edu.uet.cinema.persistence.security.TokenCipher("test-secret-not-for-production-0123456789");
        var failing=new VerificationOutbox(jdbc,tx,clock,cipher,(email,token)->{throw new IllegalStateException("simulated SMTP failure");},false);
        failing.dispatch();
        assertThat(jdbc.queryForObject("select attempts from verification_outbox where account_id=?",Integer.class,account)).isEqualTo(1);
        jdbc.update("update verification_outbox set lease_until=? where account_id=?",java.sql.Timestamp.from(clock.instant().plusSeconds(120)),account);
        clock.advance(60);outbox.dispatch();assertThat(mailbox().tokenFor(lastEmail)).isNull();
        clock.advance(60);outbox.dispatch();String token=mailbox().tokenFor(lastEmail);assertThat(token).isNotNull();
        assertThat(encrypted).doesNotContain(token);
        String hash=jdbc.queryForObject("select token_hash from email_verification_token where account_id=?",String.class,account);
        assertThat(hash).hasSize(64).isNotEqualTo(token);
        assertThat(jdbc.queryForObject("select count(*) from verification_outbox where account_id=?",Integer.class,account)).isZero();
    }

	private ResultActions login(String email, String ip) throws Exception {
		return mvc.perform(post("/api/auth/login").with(request -> {
			request.setRemoteAddr(ip);
			return request;
		}).contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"%s\",\"password\":\"incorrect-test-password\"}".formatted(email)));
	}

	private String customer() throws Exception {
		String email = "ct-customer-" + UUID.randomUUID() + "@example.com";
        lastEmail=email;
		mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"%s\",\"password\":\"password123\",\"fullName\":\"C acceptance\"}".formatted(email)))
			.andExpect(status().isCreated());
		String response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return JsonPath.read(response, "$.accessToken");
	}

	private String bookingBody() {
		UUID cinemaId = cinemas.create("C acceptance " + UUID.randomUUID(), "Test address").id();
		var hall = auditoriums.create(cinemaId, "Hall", 1, 1, List.of(), List.of());
		UUID movieId = movies.create("C acceptance", "Test", 90, "Drama", AgeRating.P,
			LocalDate.of(2026, 9, 1), "poster").id();
		UUID showtimeId = showtimes.create(movieId, hall.id(), Instant.now().plus(1, ChronoUnit.DAYS), 100_000).id();
		return "{\"showtimeId\":\"%s\",\"seatIds\":[\"%s\"]}"
			.formatted(showtimeId, hall.seats().getFirst().id());
	}

	private ResultActions hold(String token, String body) throws Exception {
		return mvc.perform(post("/api/bookings").header("Authorization", "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON).content(body));
	}
}
