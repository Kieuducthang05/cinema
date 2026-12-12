"""Compare PostgreSQL seat acquisition strategies in an isolated schema."""
import argparse
import math
import os
import statistics
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier

import psycopg
from psycopg import sql


def measure(db, schema, workers, rounds, shared, lock_first):
    # Each round starts with fresh seats. All workers reach the barrier before racing.
    seats_per_round = 1 if shared else workers
    with db.transaction():
        db.execute("truncate seat_slot, booked_seat")
        db.execute("insert into seat_slot select generate_series(1, %s)", (rounds * seats_per_round,))

    ready = Barrier(workers, timeout=30)

    def client(index):
        timings = []
        wins = deadlocks = 0
        with psycopg.connect(os.environ["SEAT_LOCK_DSN"], autocommit=True) as conn:
            conn.execute(sql.SQL("set search_path to {}").format(sql.Identifier(schema)))
            for wave in range(rounds):
                seat = 1 + wave * seats_per_round + (0 if shared else index)
                ready.wait()
                start = time.perf_counter_ns()
                try:
                    with conn.transaction():
                        if lock_first:
                            conn.execute("select seat_id from seat_slot where seat_id = %s for update", (seat,))
                        occupied = conn.execute("select 1 from booked_seat where seat_id = %s", (seat,)).fetchone()
                        if not occupied:
                            conn.execute("insert into booked_seat values (%s)", (seat,))
                    wins += int(not occupied)
                except psycopg.errors.UniqueViolation:
                    pass  # A competing insert committed after the availability check.
                except psycopg.errors.DeadlockDetected:
                    deadlocks += 1
                timings.append((start, time.perf_counter_ns()))
        return wins, deadlocks, timings

    with ThreadPoolExecutor(max_workers=workers) as pool:
        results = list(pool.map(client, range(workers)))
    wins = sum(r[0] for r in results)
    deadlocks = sum(r[1] for r in results)
    rows, distinct = db.execute("select count(*), count(distinct seat_id) from booked_seat").fetchone()
    if (wins, rows, distinct) != (rounds * seats_per_round,) * 3 or deadlocks:
        raise RuntimeError(f"wins={wins}, occupied={rows}, distinct={distinct}, deadlocks={deadlocks}")
    waves = list(zip(*(r[2] for r in results)))
    # Sum active wave durations so connection startup and the inter-wave barrier are excluded.
    elapsed = sum(max(end for _, end in w) - min(start for start, _ in w) for w in waves)
    durations = sorted((end - start) / 1e6 for w in waves for start, end in w)
    p95 = durations[math.ceil(.95 * len(durations)) - 1]
    return len(durations) * 1e9 / elapsed, p95, wins, deadlocks


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--workers", type=int, default=8)
    parser.add_argument("--rounds", type=int, default=100)
    parser.add_argument("--pairs", type=int, default=4)
    args = parser.parse_args()
    if min(args.workers, args.rounds, args.pairs) < 1:
        parser.error("workers, rounds and pairs must all be positive")

    schema = "seat_lock_" + uuid.uuid4().hex
    with psycopg.connect(os.environ["SEAT_LOCK_DSN"], autocommit=True) as db:
        db.execute(sql.SQL("create schema {}").format(sql.Identifier(schema)))
        try:
            db.execute(sql.SQL("set search_path to {}").format(sql.Identifier(schema)))
            db.execute("create table seat_slot (seat_id integer primary key)")
            db.execute("create table booked_seat (seat_id integer primary key)")
            for shared in (False, True):
                samples = {False: [], True: []}
                for pair in range(args.pairs):
                    for lock_first in ((True, False) if pair % 2 else (False, True)):
                        result = measure(db, schema, args.workers, args.rounds, shared, lock_first)
                        samples[lock_first].append(result)
                for lock_first, runs in samples.items():
                    rate = statistics.median(r[0] for r in runs)
                    p95 = statistics.median(r[1] for r in runs)
                    print(f"{'shared' if shared else 'distinct'} lock_first={lock_first}: "
                          f"{rate:.1f} attempts/s, p95={p95:.2f} ms, "
                          f"wins/run={runs[0][2]}, deadlocks={sum(r[3] for r in runs)}")
        finally:
            db.execute(sql.SQL("drop schema {} cascade").format(sql.Identifier(schema)))


if __name__ == "__main__":
    main()
