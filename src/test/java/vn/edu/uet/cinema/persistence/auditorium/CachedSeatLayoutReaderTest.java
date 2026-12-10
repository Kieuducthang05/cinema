package vn.edu.uet.cinema.persistence.auditorium;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import vn.edu.uet.cinema.business.NotFoundException;
import vn.edu.uet.cinema.business.auditorium.*;

class CachedSeatLayoutReaderTest {

	private final AuditoriumRepository repository = mock(AuditoriumRepository.class);
	private final AtomicLong nanos = new AtomicLong();
	private final Cache<UUID, List<Seat>> cache = Caffeine.newBuilder().maximumSize(2)
		.expireAfterWrite(Duration.ofMinutes(10)).ticker(nanos::get).build();
	private final CachedSeatLayoutReader reader = new CachedSeatLayoutReader(repository, cache);
	private final Auditorium hall = hall();

	@Test
	void expiresExactlyAtTtlWithoutExtendingOnReadAndKeepsImmutableOrder() {
		when(repository.findById(hall.id())).thenReturn(Optional.of(hall));
		List<Seat> cold = reader.seats(hall.id());
		nanos.set(Duration.ofMinutes(10).toNanos() - 1);
		assertThat(reader.seats(hall.id())).isSameAs(cold).containsExactlyElementsOf(hall.seats());
		assertThatThrownBy(() -> cold.clear()).isInstanceOf(UnsupportedOperationException.class);
		verify(repository, times(1)).findById(hall.id());
		nanos.incrementAndGet();
		assertThat(reader.seats(hall.id())).containsExactlyElementsOf(cold);
		verify(repository, times(2)).findById(hall.id());
	}

	@Test
	void boundsRoomCountAndReloadsEvictedLayout() {
		when(repository.findById(any())).thenAnswer(call -> Optional.of(new Auditorium(call.getArgument(0),
			hall.cinemaId(), "Hall", 1, 2, hall.seats())));
		List<UUID> rooms = java.util.stream.IntStream.range(0, 20).mapToObj(i -> UUID.randomUUID()).toList();
		rooms.forEach(reader::seats);
		cache.cleanUp();
		assertThat(cache.estimatedSize()).isLessThanOrEqualTo(2);
		UUID evicted = rooms.stream().filter(id -> cache.getIfPresent(id) == null).findFirst().orElseThrow();
		assertThat(reader.seats(evicted)).containsExactlyElementsOf(hall.seats());
		verify(repository, times(2)).findById(evicted);
	}

	@Test
	void missingRoomAndFailedLoadsAreNotCached() {
		when(repository.findById(hall.id())).thenReturn(Optional.empty())
			.thenThrow(new IllegalStateException("database unavailable")).thenReturn(Optional.of(hall));
		assertThatThrownBy(() -> reader.seats(hall.id())).isInstanceOf(NotFoundException.class);
		assertThatThrownBy(() -> reader.seats(hall.id())).isInstanceOf(IllegalStateException.class);
		assertThat(reader.seats(hall.id())).isEqualTo(hall.seats());
		verify(repository, times(3)).findById(hall.id());
	}

	@Test
	void concurrentColdReadersShareOneLoad() throws Exception {
		CountDownLatch loaded = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		when(repository.findById(hall.id())).thenAnswer(call -> {
			loaded.countDown();
			if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("load not released");
			return Optional.of(hall);
		});
		try (var workers = Executors.newFixedThreadPool(8)) {
			var futures = java.util.stream.IntStream.range(0, 8)
				.mapToObj(i -> workers.submit(() -> reader.seats(hall.id()))).toList();
			try {
				assertThat(loaded.await(5, TimeUnit.SECONDS)).isTrue();
			} finally {
				release.countDown();
			}
			for (var future : futures) assertThat(future.get(5, TimeUnit.SECONDS)).isEqualTo(hall.seats());
		}
		verify(repository, times(1)).findById(hall.id());
	}

	@Test
	void commitInvalidationCannotLeaveAnOldInFlightLoadCached() throws Exception {
		CountDownLatch loaded = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		CountDownLatch invalidating = new CountDownLatch(1);
		Auditorium changed = new Auditorium(hall.id(), hall.cinemaId(), "Hall", 1, 1,
			List.of(new Seat(UUID.randomUUID(), "A", 1, SeatType.VIP)));
		when(repository.findById(hall.id())).thenAnswer(call -> {
			loaded.countDown();
			if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("load not released");
			return Optional.of(hall);
		}).thenReturn(Optional.of(changed));
		try (var workers = Executors.newFixedThreadPool(2)) {
			var load = workers.submit(() -> reader.seats(hall.id()));
			assertThat(loaded.await(5, TimeUnit.SECONDS)).isTrue();
			var invalidate = workers.submit(() -> {
				invalidating.countDown();
				reader.afterCommit(new SeatLayoutChanged(hall.id()));
			});
			try {
				assertThat(invalidating.await(5, TimeUnit.SECONDS)).isTrue();
			} finally {
				release.countDown();
			}
			assertThat(load.get(5, TimeUnit.SECONDS)).isEqualTo(hall.seats());
			invalidate.get(5, TimeUnit.SECONDS);
			assertThat(reader.seats(hall.id())).isEqualTo(changed.seats());
		}
	}

	private static Auditorium hall() {
		return new Auditorium(UUID.randomUUID(), UUID.randomUUID(), "Hall", 1, 2, List.of(
			new Seat(UUID.randomUUID(), "A", 1, SeatType.STANDARD),
			new Seat(UUID.randomUUID(), "A", 2, SeatType.VIP)));
	}
}
