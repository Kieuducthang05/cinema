"""Isolated local integration load test. Run from the repository root after Maven package."""

import argparse, tempfile
import concurrent.futures, hashlib, http.client, json, os, secrets, shutil, socket
import subprocess as sp
import sys, time, uuid
from pathlib import Path

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path("loadtest").resolve()))
from report import metric, verdict

ROOT = Path.cwd()
OUT = ROOT / "target" / ("abc-" + time.strftime("%Y%m%d-%H%M%S"))
OUT.mkdir(parents=True)
print(OUT, flush=True)
parser = argparse.ArgumentParser()
mode = parser.add_mutually_exclusive_group()
mode.add_argument("--payment-check", action="store_true")
mode.add_argument("--pool-check", action="store_true")
mode.add_argument("--stress-check", action="store_true", help="Payment check with an extra 70/s burst")
mode.add_argument("--diagnose", action="store_true")
parser.add_argument("--pool", type=int, default=10)
parser.add_argument("--jar", type=Path)
parser.add_argument("--label", default="working-tree")
parser.add_argument("--vu-factor", type=int, choices=(1, 2), default=1)
parser.add_argument(
    "--native-pg", action="store_true", help="Run a private local PostgreSQL cluster on a Linux notebook"
)
args = parser.parse_args()
JAR = (args.jar or next(Path("target").glob("cinema-*.jar"))).resolve()
K6 = os.environ.get("K6_EXE") or shutil.which("k6")
assert K6 and JAR.is_file()
payment_check = args.payment_check or args.stress_check
# Keep even a fully delivered schedule below three paid holds per account.
if args.diagnose:
    N = 350
elif args.pool_check:
    N = 700
elif args.stress_check:
    N = 1400
elif args.payment_check:
    N = 1000
else:
    N = 2400
PG = "abc-test-" + uuid.uuid4().hex[:10]
secret = lambda: secrets.token_hex(32)
admin, webhook_key, dbpass = secret(), secret(), secret()


def command(*args, input=None):
    return sp.check_output(args, input=input, text=True).strip()


def sql(q):
    if args.native_pg:
        return command(
            *pguser,
            "psql",
            "-h",
            pgdir,
            "-p",
            dbport,
            "-d",
            "cinema",
            "-qAtX",
            "-v",
            "ON_ERROR_STOP=1",
            input=q,
        )
    return command(
        "docker", "exec", "-i", PG, "psql", "-qAtX", "-U", "cinema", "-v", "ON_ERROR_STOP=1", input=q
    )


def api(path, body=None, token=None, ip="127.0.0.1", expected=200):
    c = http.client.HTTPConnection("127.0.0.1", port, timeout=35, source_address=(ip, 0))
    try:
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = "Bearer " + token
        c.request(
            "POST" if body is not None else "GET",
            "/api/" + path,
            json.dumps(body) if body is not None else None,
            headers,
        )
        res = c.getresponse()
        raw = res.read()
        if res.status != expected:
            raise RuntimeError((path, res.status, raw[:150]))
        return json.loads(raw)
    finally:
        c.close()


def login(i):
    return api(
        "auth/login",
        {"email": f"loadtest-{i}@loadtest.local", "password": "loadtest-password"},
        ip=f"127.1.{i//200}.{i%200+1}",
    )["accessToken"]


def save(path, obj):
    (OUT / path).write_text(json.dumps(obj, indent=2), encoding="utf-8")


def progress(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


def sample():
    # Hikari cumulative acquisition timer, plus server-side SQL elapsed time including lock waits.
    c = http.client.HTTPConnection("127.0.0.1", port, timeout=10)
    try:
        c.request(
            "GET",
            "/actuator/metrics/hikaricp.connections.acquire",
            headers={"Authorization": "Bearer " + auth},
        )
        res = c.getresponse()
        if res.status != 200:
            raise RuntimeError(("Hikari metrics", res.status))
        m = {v["statistic"]: v["value"] for v in json.loads(res.read())["measurements"]}
    finally:
        c.close()
    stats = sql(
        """select coalesce(sum(calls) filter(where query ilike 'commit%'),0),
           coalesce(sum(total_exec_time) filter(where query ilike 'commit%'),0),
           coalesce(sum(calls) filter(where query ilike 'select pg_advisory_xact_lock%'),0),
           coalesce(sum(total_exec_time) filter(where query ilike 'select pg_advisory_xact_lock%'),0),
           coalesce(sum(calls) filter(where query ilike '%api_rate_bucket%' and query not ilike '%pg_stat_statements%'),0)
           from pg_stat_statements where dbid=(select oid from pg_database where datname=current_database()) and toplevel"""
    )
    return dict(
        acquire_count=m["COUNT"],
        acquire_ms=m["TOTAL_TIME"] * 1000,
        **dict(
            zip(
                ("commit_count", "commit_ms", "limiter_count", "limiter_ms", "bucket_sql"),
                map(float, stats.split("|")),
            )
        ),
    )


def run(name, rate, duration, mode="mixed"):
    global offset
    j = len(steps) + 1
    path = OUT / (name + ".json")
    ips = "127.0.0.1" if mode == "race" else f"127.2.{j}.1-127.2.{j+1}.254"
    # Distinct loopback sources per virtual client. No changes to application limits.
    env2 = {
        **{
            k: v
            for k, v in env.items()
            if k not in ("DB_PASSWORD", "ADMIN_PASSWORD", "JWT_SECRET", "FAKE_PAYMENT_WEBHOOK_SECRET")
        },
        "PORT": str(port),
        "TOKENS_FILE": tokens_path.as_posix(),
        "SLOTS_FILE": (OUT / "slots.json").as_posix(),
        "CUSTOMERS": str(N),
        "FAKE_KEY": webhook_key,
        "RATE": str(rate),
        "SECONDS": str(duration),
        "OFFSET": str(offset),
        "MODE": mode,
        "RESULT_PATH": path.as_posix(),
        "K6_NO_USAGE_REPORT": "true",
    }
    env2["ABC_TRACE"] = "1" if args.diagnose else "0"
    env2["VU_FACTOR"] = str(args.vu_factor)
    before = sample()
    progress("run", name, rate, duration, offset)
    with open(OUT / (name + ".log"), "w") as log:
        sp.run(
            [K6, "run", "-q", "--local-ips", ips, "loadtest/abc/flow.js"],
            env=env2,
            stdout=log,
            stderr=sp.STDOUT,
            check=True,
            timeout=duration + 90,
        )
    data = json.loads(path.read_text())

    def count(k):
        return int(metric(data, k, "count") or 0)

    it = count("iterations")
    r = dict(
        name=name,
        mode=mode,
        seconds=duration,
        iterations=it,
        requests=count("http_reqs"),
        **verdict(data),
    )
    r.update({k: v["values"]["count"] for k, v in data["metrics"].items() if k.startswith("abc_")})
    r["p95_by_op"] = {
        k[3:]: v["values"]["p(95)"] for k, v in data["metrics"].items() if k.startswith("ms_")
    }
    after = sample()
    delta = {k: after[k] - before[k] for k in after}
    for key in ("acquire", "commit", "limiter"):
        if delta[key + "_count"]:
            delta[key + "_avg_ms"] = round(delta[key + "_ms"] / delta[key + "_count"], 4)
    r["telemetry"] = delta
    steps.append(r)
    if mode != "race":
        offset += (rate * duration // (5 if mode == "mixed" else 1)) + 2
    save("results.json", result)
    progress(
        name,
        r["status"],
        it,
        r["requests"],
        round(r["p95"] or -1, 2),
        r.get("abc_paid"),
        r.get("abc_conflicts"),
        r.get("abc_limited"),
        r["checks"],
        r["reasons"],
    )
    return r


def audit():
    fields = {
        "bookings": "select count(*) from booking",
        "confirmed": "select count(*) from booking where status='CONFIRMED'",
        "cancelled": "select count(*) from booking where status='CANCELLED'",
        "pending": "select count(*) from booking where status='PENDING'",
        "occupied": "select count(*) from booked_seat",
        "duplicate_seats": "select count(*) from (select 1 from booked_seat group by showtime_id,seat_id having count(*)>1) x",
        "holds": "select count(*) from hold_created",
        "max_per_user": "select max(c) from (select count(*) c from hold_created group by account_id) x",
        "attempts": "select count(*) from payment_attempt",
        "paid": "select count(*) from payment_attempt where status='SUCCEEDED'",
        "paid_total": "select coalesce(sum(amount),0) from payment_attempt where status='SUCCEEDED'",
        "webhooks": "select count(*) from payment_event",
        "applied": "select count(*) from payment_event where processing_outcome='APPLIED'",
        "refunds": "select count(*) from refund_request",
        "refunded_once": "select count(*) from refund_request where status='SUCCEEDED' and attempt_count=1",
        "refund_total": "select coalesce(sum(amount),0) from refund_request where status='SUCCEEDED'",
        "deadlocks": "select deadlocks from pg_stat_database where datname='cinema'",
        "mismatch": """select count(*) from booking b
           left join booking_item i on i.booking_id=b.id
           left join booked_seat s on s.booking_id=b.id and s.seat_id=i.seat_id
           left join payment_attempt p on p.booking_id=b.id
           left join payment_event e on e.payment_attempt_id=p.id
           left join hold_created h on h.booking_id=b.id
           left join refund_request r on r.payment_attempt_id=p.id
           where i.booking_id is null or h.account_id is distinct from b.customer_id
           or (b.status='CANCELLED')<>(s.booking_id is null)
           or (b.status='PENDING')<>(p.id is null)
           or (p.id is not null and (p.status<>'SUCCEEDED' or p.amount<>i.price or e.processing_outcome is distinct from 'APPLIED'))
           or (b.status='CANCELLED')<>(r.id is not null)
           or (r.id is not null and (r.amount<>p.amount or r.status<>'SUCCEEDED' or r.booking_id<>b.id))""",
    }
    values = sql("select " + ",".join("(" + q + ")" for q in fields.values())).split("|")
    return dict(zip(fields, map(int, values)))


def start_refunds():
    # Cancel a fully occupied screening. The trial seat used in the race is in a separate screening.
    sid, num = sql("""select showtime_id,count(*) from booking where status='CONFIRMED'
                 group by showtime_id order by count(*) desc,showtime_id limit 1""").split("|")
    t = time.monotonic()
    ack = api(
        "showtimes/" + sid + "/cancellation",
        {"reason": "EQUIPMENT_FAILURE", "note": "Local k6 integration test"},
        auth,
    )
    assert ack["status"] == "CANCELLED"
    result["cancellation"] = {"tickets": int(num), "api_ms": round(1000 * (time.monotonic() - t), 2)}
    progress("refund queue", result["cancellation"])
    return t


def finish_refunds(t):
    while time.monotonic() - t < 160:
        n = sql("select count(*) from refund_request where status='SUCCEEDED'")
        if int(n) == result["cancellation"]["tickets"]:
            break
        time.sleep(2)
    result["cancellation"]["db_span_seconds"] = float(
        sql("""select coalesce(extract(epoch from max(updated_at)-min(created_at)),0)
                                                       from refund_request""")
    )
    db = audit()
    db["k6_paid"] = sum(r.get("abc_paid", 0) for r in steps)
    db["k6_winners"] = sum(r.get("abc_winning", 0) for r in steps)
    db["ok"] = (
        db["bookings"] == db["holds"] == db["k6_paid"] + db["k6_winners"]
        and db["attempts"] == db["paid"] == db["webhooks"] == db["applied"] == db["k6_paid"]
        and db["pending"] == db["k6_winners"]
        and db["occupied"] == db["confirmed"] + db["pending"]
        and db["refunded_once"] == db["refunds"] == db["cancelled"] == result["cancellation"]["tickets"]
        and db["mismatch"] == db["deadlocks"] == db["duplicate_seats"] == 0
        and db["max_per_user"] <= 3
    )
    result["audit"] = db
    result["end"] = time.strftime("%Y-%m-%d %H:%M:%S %z")
    save("results.json", result)
    progress("audit", db)
    if not db["ok"]:
        raise RuntimeError("Check results.json, DB audit failed")


proc = None
tokens_path = OUT / "tokens.json"
try:
    if args.native_pg:
        pguser = ["runuser", "-u", "postgres", "--"]
        pgbin = Path(command("pg_config", "--bindir"))
        tmp = tempfile.TemporaryDirectory(prefix="cinema-test-", dir="/tmp")
        pgdir = tmp.name
        shutil.chown(pgdir, user="postgres")
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            dbport = str(sock.getsockname()[1])
        command(
            *pguser,
            pgbin / "initdb",
            "-D",
            pgdir,
            "--auth-local=peer",
            "--auth-host=scram-sha-256",
            "--encoding=UTF8",
            "--locale=C",
        )
        command(
            *pguser,
            pgbin / "pg_ctl",
            "-D",
            pgdir,
            "-l",
            pgdir + "/pg.log",
            "-w",
            "-o",
            f"-k {pgdir} -p {dbport} -h 127.0.0.1 -c shared_preload_libraries=pg_stat_statements",
            "start",
        )
        command(
            *pguser,
            "psql",
            "-h",
            pgdir,
            "-p",
            dbport,
            "-d",
            "postgres",
            "-X",
            "-v",
            "ON_ERROR_STOP=1",
            input=f"CREATE USER cinema PASSWORD '{dbpass}'; CREATE DATABASE cinema OWNER cinema;",
        )
    else:
        sp.run(
            [
                "docker",
                "run",
                "--rm",
                "-d",
                "--name",
                PG,
                "--cpus=2",
                "--memory=1536m",
                "-p",
                "127.0.0.1::5432",
                "-e",
                "POSTGRES_USER=cinema",
                "-e",
                "POSTGRES_PASSWORD",
                "postgres:17-alpine",
                "-c",
                "shared_preload_libraries=pg_stat_statements",
            ],
            env={**os.environ, "POSTGRES_PASSWORD": dbpass},
            check=True,
        )
        dbport = command("docker", "port", PG, "5432/tcp").split(":")[-1]
        for _ in range(60):
            if (
                sp.run(
                    ["docker", "exec", PG, "pg_isready", "-h", "127.0.0.1", "-U", "cinema"],
                    stdout=sp.DEVNULL,
                ).returncode
                == 0
            ):
                break
            time.sleep(1)
        else:
            raise RuntimeError("PostgreSQL startup timeout")
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        port = s.getsockname()[1]
    env = {
        k: v
        for k, v in os.environ.items()
        if not k.startswith(
            (
                "SPRING_",
                "APP_",
                "PAYMENT_",
                "SEPAY_",
                "KAGGLE_",
                "SMTP_",
                "SERVER_",
                "REFUND_",
                "ADMIN_",
                "DB_",
                "MANAGEMENT_",
                "FAKE_PAYMENT_",
                "EMAIL_",
            )
        )
    }
    env.update(
        DB_URL="jdbc:postgresql://127.0.0.1:" + dbport + "/cinema",
        DB_USERNAME="cinema",
        DB_PASSWORD=dbpass,
        ADMIN_PASSWORD=admin,
        JWT_SECRET=secret(),
        FAKE_PAYMENT_WEBHOOK_SECRET=webhook_key,
        PAYMENT_PROVIDER="fake",
    )
    progress("starting", port, PG)
    tools = ROOT / "target" / "a4-f2-tools"
    agent = ["-javaagent:" + str(tools / "f2-agent.jar")] if args.diagnose else []
    with open(OUT / "spring.log", "w") as log:
        proc = sp.Popen(
            [
                "java",
                *agent,
                "-XX:ActiveProcessorCount=4",
                "-Xms512m",
                "-Xmx1536m",
                "-jar",
                str(JAR),
                "--spring.datasource.hikari.maximum-pool-size=" + str(args.pool),
                "--server.address=127.0.0.1",
                "--server.port=" + str(port),
                "--management.health.mail.enabled=false",
            ],
            cwd=OUT,
            env=env,
            stdout=log,
            stderr=sp.STDOUT,
        )
    for _ in range(120):
        if proc.poll() is not None:
            raise RuntimeError("Java exited, see spring.log")
        try:
            api("showtimes?date=2026-01-01")
            break
        except Exception:
            time.sleep(1)
    else:
        raise RuntimeError("startup timeout")
    sql("create extension if not exists pg_stat_statements")
    sql(Path("loadtest/seed.sql").read_text(encoding="utf-8"))
    progress(
        "seed",
        sql(
            "select count(*) from showtime;select count(*) from account where email_verified_at is not null;select max(version::int) from flyway_schema_history;"
        ),
    )
    auth = api("auth/login", dict(email="admin@cinema.local", password=admin))["accessToken"]
    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        tokens = []
        for i, t in enumerate(pool.map(login, range(1, N + 401)), 1):
            tokens.append(t)
            if i % 400 == 0:
                progress("logged in", i)
    tokens_path.write_text(json.dumps(tokens))
    progress("ready")
    slots = [
        s.split("|")
        for s in sql("""select t.id, s.id from showtime t join seat s on s.auditorium_id=t.auditorium_id
        order by t.starts_at,t.id,s.row_letter,s.seat_number limit 8000""").splitlines()
    ]
    slots = slots[:1] + slots[120:]
    save("slots.json", slots)
    steps = []
    result = {
        "label": args.label,
        "pool": args.pool,
        "vu_factor": args.vu_factor,
        "schema": sql("select max(version::int) from flyway_schema_history"),
        "commit": command("git", "rev-parse", "HEAD") if (ROOT / ".git").exists() else args.label,
        "jar": hashlib.sha256(JAR.read_bytes()).hexdigest(),
        "k6": command(K6, "version"),
        "start": time.strftime("%Y-%m-%d %H:%M:%S %z"),
        "steps": steps,
    }
    offset = 0
    race = run("one-ip", 100, 1, "race")
    assert (
        race.get("abc_winning") == 1
        and race.get("abc_conflicts") == 59
        and race.get("abc_limited") == race["iterations"] - 60
    ), race
    if args.diagnose:
        run("warm", 25, 8)
        command(
            "jcmd", str(proc.pid), "JFR.start", "name=abc", "settings=" + str(tools / "f2-profile.jfc")
        )
        run("trace-150", 150, 15)
        command("jcmd", str(proc.pid), "JFR.stop", "name=abc", "filename=" + str(OUT / "trace.jfr"))
        command(
            "java", "-cp", str(tools / "classes"), "cinema.f2.F2Export", str(OUT / "trace.jfr"), str(OUT)
        )
        import csv, statistics

        with open(OUT / "requests.csv", encoding="utf8") as csvfile:
            traced = list(csv.DictReader(csvfile))
        result["trace"] = {}
        for endpoint, status in (("hold", "201"), ("hold", "409"), ("payment", "201")):
            group = [x for x in traced if x["endpoint"] == endpoint and x["status"] == status]
            result["trace"][endpoint + status] = dict(
                count=len(group),
                **{
                    k: round(statistics.mean(float(x[k]) for x in group), 4)
                    for k in ("ms", "acquireMs", "sqlMs", "commitMs", "sqlCount")
                },
            )
        result["cancellation"] = {"tickets": 0}
        t_cancel = time.monotonic()
    elif args.pool_check:
        run("warm", 25, 8)
        for rate, sec in ((100, 12), (150, 15), (200, 15)):
            run("mixed-" + str(rate), rate, sec)
        run("payment-40", 40, 15, "payment")
        result["cancellation"] = {"tickets": 0}
        t_cancel = time.monotonic()
    elif payment_check:
        # Independent replication on a fresh database with the same application settings.
        run("mixed-100-control", 100, 30)
        result["before_cancellation"] = audit()
        t_cancel = start_refunds()
        for rate in (20, 30, 40, 25):
            if rate == 25 and args.stress_check:
                run("payment-70", 70, 15, "payment")
            run("pay-control-" + str(rate), rate, 20, "payment")
    else:
        warm = run("warm", 25, 10)
        if warm["checks"] != 1:
            raise RuntimeError(warm)
        for rate, sec in [(50, 30), (100, 60), (150, 30), (200, 30), (300, 20)]:
            r = run("mixed-" + str(rate), rate, sec)
            if r["errors"] > 0.02 or (r["status"] == "broke" and steps[-2]["status"] == "broke"):
                break
        run("repeat-100", 100, 30)
        for rate in (40, 70):
            r = run("payment-" + str(rate), rate, 15, "payment")
            if r["errors"] > 0.02:
                break

        # New customers and distinct screenings allow a repeat under the same 3-hold quota.
        result["before_cancellation"] = audit()
        progress("before cancellation", result["before_cancellation"])
        t_cancel = start_refunds()
        with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
            tokens = list(pool.map(login, range(2801, 5601)))
        tokens_path.write_text(json.dumps(tokens))
        slots = [
            s.split("|")
            for s in sql(
                """select t.id, s.id from showtime t join seat s on s.auditorium_id=t.auditorium_id
            order by t.starts_at,t.id,s.row_letter,s.seat_number offset 8400 limit 8000"""
            ).splitlines()
        ]
        slots = slots[:1] + slots[120:]
        save("slots.json", slots)
        offset = 0
        race = run("one-ip-warm", 100, 1, "race")
        assert (
            race.get("abc_winning") == 1
            and race.get("abc_conflicts") == 59
            and race.get("abc_limited") == race["iterations"] - 60
        ), race
        run("mixed-refund-100", 100, 45)
        run("mixed-125", 125, 30)
        run("mixed-75", 75, 30)
        run("mixed-final-100", 100, 45)
        for rate in (20, 30, 40):
            run("payment-repeat-" + str(rate), rate, 20, "payment")
    finish_refunds(t_cancel)
    # Check the negative paths on fresh seats outside the measured windows.
    acct = sql(
        """select a.email from account a join hold_created h on a.id=h.account_id
        where a.email like 'loadtest-%@loadtest.local' group by a.id,a.email having count(*)=3 order by a.email limit 1"""
    )
    if args.diagnose or (not acct and args.pool_check):
        progress("No guard probes in diagnostic mode or when no customer reached quota")
        sys.exit(0)
    if not acct:
        raise RuntimeError("No customer at quota in this run")
    blocked = api("auth/login", dict(email=acct, password="loadtest-password"), ip="127.3.0.10")[
        "accessToken"
    ]
    credentials = dict(email="unverified-abc@example.com", password=secret()[:20])
    api("auth/register", dict(**credentials, fullName="Local integration"), expected=201)
    unverified = api("auth/login", credentials, ip="127.3.0.11")["accessToken"]

    def guard(i):
        show, seat = slots[-1 - i]
        tok, expected, code = (
            (blocked, 429, "HOLD_QUOTA_EXCEEDED") if i < 8 else (unverified, 403, "EMAIL_NOT_VERIFIED")
        )
        body = api(
            "bookings", dict(showtimeId=show, seatIds=[seat]), tok, "127.3.0.12", expected=expected
        )
        if body.get("code") != code:
            raise RuntimeError(("Guard failure", code, body.get("code")))
        return code

    with concurrent.futures.ThreadPoolExecutor(max_workers=16) as pool:
        # With a short sweep the same account can already have three requests
        # in the last minute. Keep this probe below the API rate limit of ten.
        codes = list(pool.map(guard, range(1 if args.pool_check else 0, 16)))
    result["guard_checks"] = {k: codes.count(k) for k in sorted(set(codes))}
    assert audit() == {k: v for k, v in result["audit"].items() if not k.startswith("k6_") and k != "ok"}
    result["guard_checks"]["booking_tables_unchanged"] = True
    save("results.json", result)
    progress("guards", result["guard_checks"])


finally:
    tokens_path.unlink(missing_ok=True)
    if proc and proc.poll() is None:
        proc.terminate()
        proc.wait(timeout=15)
    if args.native_pg:
        if "tmp" in globals():
            if (Path(pgdir) / "postmaster.pid").exists():
                command(*pguser, pgbin / "pg_ctl", "-D", pgdir, "-m", "fast", "-w", "stop")
            tmp.cleanup()
    else:
        sp.run(["docker", "rm", "-f", PG], stdout=sp.DEVNULL)
