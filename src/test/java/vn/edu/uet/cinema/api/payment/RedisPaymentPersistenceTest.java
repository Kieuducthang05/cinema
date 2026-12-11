package vn.edu.uet.cinema.api.payment;

import static org.assertj.core.api.Assertions.*;
import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import vn.edu.uet.cinema.TestcontainersConfiguration;
import vn.edu.uet.cinema.business.account.AccountService;
import vn.edu.uet.cinema.business.auditorium.AuditoriumService;
import vn.edu.uet.cinema.business.cinema.CinemaService;
import vn.edu.uet.cinema.business.movie.*;
import vn.edu.uet.cinema.business.showtime.*;
import vn.edu.uet.cinema.business.booking.*;
import vn.edu.uet.cinema.business.payment.*;
import vn.edu.uet.cinema.persistence.payment.cache.PaymentStatusCache;
import vn.edu.uet.cinema.persistence.payment.gateway.fake.FakePaymentAdapter;

/** Real PostgreSQL + Redis: stale-fill races, admin cancellation, refund completion, ownership, TTL, outage. */
@Testcontainers
@DirtiesContext
@SpringBootTest(properties={"app.payment.redis.enabled=true","spring.data.redis.timeout=200ms",
    "spring.data.redis.connect-timeout=200ms","spring.jpa.properties.hibernate.generate_statistics=true"})
@Import(TestcontainersConfiguration.class)
class RedisPaymentPersistenceTest {
    @Container static final GenericContainer<?> REDIS=new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    @DynamicPropertySource static void redisProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.data.redis.host",REDIS::getHost);
        properties.add("spring.data.redis.port",()->REDIS.getMappedPort(6379));
    }
    @Autowired AccountService accounts;
    @Autowired CinemaService cinemas;
    @Autowired AuditoriumService auditoriums;
    @Autowired MovieService movies;
    @Autowired ShowtimeService showtimes;
    @Autowired BookingService bookings;
    @Autowired PaymentService payments;
    @Autowired RefundService refunds;
    @Autowired FakePaymentAdapter gateway;
    @Autowired PaymentStatusCache cache;
    @Autowired StringRedisTemplate redis;
    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;

    @Test void realRedisRemainsCorrectAcrossStaleFillsCancellationRefundAndOutage() {
        Instant now=Instant.now();
        UUID owner=accounts.registerCustomer("redis-"+UUID.randomUUID()+"@example.com","password123","Customer").id();
        UUID cinema=cinemas.create("Redis integration","Address").id();
        var hall=auditoriums.create(cinema,"Hall",1,1,List.of(),List.of());
        UUID movie=movies.create("Film","Test",90,"Drama",AgeRating.P,LocalDate.of(2026,9,1),"poster").id();
        UUID showtime=showtimes.create(movie,hall.id(),now.plusSeconds(86400),100000).id();
        Booking hold=bookings.book(owner,showtime,List.of(hall.seats().getFirst().id()),now);
        var checkout=payments.initiatePayment(owner,hold.id(),now);
        PaymentSummary pending=payments.getPayment(owner,hold.id(),now);
        String key="cinema:payment:summary:"+hold.id();
        assertThat(redis.getExpire(key,java.util.concurrent.TimeUnit.MILLISECONDS)).isBetween(1L,5000L);
        var stats=entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        stats.clear();
        assertThat(payments.getPayment(owner,hold.id(),now).attempt().status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(stats.getPrepareStatementCount()).as("A cache hit validates ownership/version in one SQL").isEqualTo(1);
        assertThatThrownBy(()->payments.getPayment(UUID.randomUUID(),hold.id(),now))
            .isInstanceOf(vn.edu.uet.cinema.business.NotFoundException.class);
        String ref=checkout.attempt().merchantReference();
        byte[] body=("{\"eventId\":\"redis-paid\",\"merchantReference\":\"%s\",\"providerTransactionId\":\"redis-tx\","
            +"\"status\":\"SUCCEEDED\",\"amount\":100000,\"currency\":\"VND\"}").formatted(ref).getBytes(StandardCharsets.UTF_8);
        payments.handleWebhook("fake",new RawWebhookRequest("fake",body,
            Map.of(FakePaymentAdapter.SIGNATURE_HEADER,gateway.signWebhookPayload(body))),()->now.plusSeconds(1));
        // A second process fills the cache from its OLD read after the writer's eviction.
        var otherConnection=new LettuceConnectionFactory(REDIS.getHost(),REDIS.getMappedPort(6379));
        otherConnection.afterPropertiesSet(); otherConnection.start();
        try {
            var otherClient=new StringRedisTemplate(otherConnection); otherClient.afterPropertiesSet();
            otherClient.opsForValue().set(key,new tools.jackson.databind.ObjectMapper().writeValueAsString(pending),Duration.ofSeconds(5));
            PaymentSummary paid=payments.getPayment(owner,hold.id(),now.plusSeconds(2));
            assertThat(paid.attempt().status()).isEqualTo(PaymentStatus.SUCCEEDED);
            assertThat(paid.bookingStatus()).isEqualTo(BookingStatus.CONFIRMED);
            showtimes.cancel(showtime,CancellationReason.EMERGENCY,null,now.plusSeconds(3));
            // Admin cancellation does not go through PaymentService: cached refund must still be refreshed.
            cache.put(hold.id(),paid);
            PaymentSummary cancelled=payments.getPayment(owner,hold.id(),now.plusSeconds(4));
            assertThat(cancelled.refund().status()).isEqualTo(RefundStatus.REQUESTED);
            refunds.processPendingBatch(10,now.plusSeconds(5));
            cache.put(hold.id(),cancelled);
            assertThat(payments.getPayment(owner,hold.id(),now.plusSeconds(6)).refund().status()).isEqualTo(RefundStatus.SUCCEEDED);
        } finally { otherConnection.destroy(); }
        REDIS.stop();
        assertThat(payments.getPayment(owner,hold.id(),now.plusSeconds(7)).refund().status()).isEqualTo(RefundStatus.SUCCEEDED);
    }
}
