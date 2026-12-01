package vn.edu.uet.cinema.persistence.auditorium;

import java.util.UUID;

/** Published inside the write transaction; consumers act only after commit. */
record SeatLayoutChanged(UUID auditoriumId) {
}
