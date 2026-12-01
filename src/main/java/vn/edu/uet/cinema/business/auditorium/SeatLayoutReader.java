package vn.edu.uet.cinema.business.auditorium;

import java.util.List;
import java.util.UUID;

/** Static Seats in layout order; prices and occupancy belong to the Showtime. */
public interface SeatLayoutReader {

	List<Seat> seats(UUID auditoriumId);
}
