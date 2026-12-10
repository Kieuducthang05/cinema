package vn.edu.uet.cinema.persistence.auditorium;

import com.github.benmanes.caffeine.cache.Cache;
import java.util.List;
import java.util.UUID;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.edu.uet.cinema.business.NotFoundException;
import vn.edu.uet.cinema.business.auditorium.AuditoriumRepository;
import vn.edu.uet.cinema.business.auditorium.Seat;
import vn.edu.uet.cinema.business.auditorium.SeatLayoutReader;

/** Caches immutable domain values, never JPA entities or transaction-local state. */
public class CachedSeatLayoutReader implements SeatLayoutReader {

	private final AuditoriumRepository auditoriums;
	private final Cache<UUID, List<Seat>> cache;

	public CachedSeatLayoutReader(AuditoriumRepository auditoriums, Cache<UUID, List<Seat>> cache) {
		this.auditoriums = auditoriums;
		this.cache = cache;
	}

	@Override
	public List<Seat> seats(UUID auditoriumId) {
		// A transaction must see its own writes and must not publish uncommitted data.
		if (TransactionSynchronizationManager.isActualTransactionActive()) {
			return load(auditoriumId);
		}
		return cache.get(auditoriumId, this::load);
	}

	private List<Seat> load(UUID auditoriumId) {
		return List.copyOf(auditoriums.findById(auditoriumId)
			.orElseThrow(() -> new NotFoundException("Auditorium not found")).seats());
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void afterCommit(SeatLayoutChanged event) {
		// Caffeine serializes invalidation with an in-flight load for this key.
		cache.invalidate(event.auditoriumId());
	}
}
