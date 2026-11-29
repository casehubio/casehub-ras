package io.casehub.ras.drools.experiment1015b;

import io.casehub.ras.drools.experiment1015.Customer;
import io.casehub.ras.drools.experiment1015.Payment;
import io.casehub.ras.drools.experiment1015b.Model.App;
import io.casehub.ras.drools.experiment1015b.Model.Req;
import io.casehub.ras.drools.experiment1015b.Model.Tick;
import org.junit.jupiter.api.Test;
import org.kie.api.KieBase;

import java.time.Duration;
import java.util.LinkedHashMap;

import static io.casehub.ras.drools.experiment1015b.Probe.*;

/** THROWAWAY (issue 1015 round 2) problem 4: time windows. Observational. */
class P4TimeTest {

    static final String SEND = TimeDrls.SEND;
    static final long NOW_MS = NOW.toEpochMilli();
    static final long MIN = 60_000L;

    @Test
    void compileMatrix_executableModel() {
        TimeDrls.variants().forEach((name, body) -> log("P4 compile exec | " + name, tryBuildMsg(drl(body), true)));
        log("P4 compile exec | reproducer", tryBuildMsg(TimeDrls.REPRODUCER, true));
        log("P4 compile plain buildAll() on the module's own classpath | window:time(90d)",
                tryBuildMsg(drl(TimeDrls.window("90d")), false));
    }

    static final String EV = "declare Payment @role(event) @timestamp(dateMillis) end\ndeclare Tick @role(event) @timestamp(ts) end\n";

    @Test
    void noPaymentInLastNDays() {
        var c = new Customer("c1");
        var m = new LinkedHashMap<String, String>();
        m.put("(i) date comparison vs CloudEvent time, 90d", rule("r", "    $now : CloudEvent( time != null )\n    $c : Customer()\n"
                + "    not Payment( customer == $c, date.isAfter($now.getTime().toInstant().minus(java.time.Duration.ofDays(90))) )", SEND));
        m.put("(ii) temporal op vs Tick event, before[0ms,90d]", EV + rule("r", "    $t : Tick()\n    $c : Customer()\n"
                + "    not Payment( customer == $c, this before[0ms,90d] $t )", SEND));
        m.put("(ii) temporal op vs Tick event, before[0ms,2160h]", EV + rule("r", "    $t : Tick()\n    $c : Customer()\n"
                + "    not Payment( customer == $c, this before[0ms,2160h] $t )", SEND));
        m.put("(ii') temporal op vs CloudEvent declared as event with @timestamp expression",
                "declare Payment @role(event) @timestamp(dateMillis) end\n"
                        + "declare CloudEvent @role(event) @timestamp(time.toInstant().toEpochMilli()) end\n"
                        + rule("r", "    $now : CloudEvent()\n    $c : Customer()\n    not Payment( customer == $c, this before[0ms,90d] $now )", SEND));
        m.put("(ii'') temporal op on plain long values (no event roles)", rule("r", "    $t : Tick()\n    $c : Customer()\n"
                + "    not Payment( customer == $c, dateMillis before[0ms,90d] $t.ts )", SEND));
        m.put("(iii) sliding window 90d", TimeDrls.window("90d"));
        m.put("(iii) sliding window 2160h", TimeDrls.window("2160h"));
        m.forEach((name, body) -> log("P4 noPayment 90d | " + name, "none=" + count(body, c, new Tick(NOW_MS))
                + " payment10dAgo=" + count(body, c, new Tick(NOW_MS), new Payment("p", c, "1", daysAgo(10)))
                + " payment100dAgo=" + count(body, c, new Tick(NOW_MS), new Payment("p", c, "1", daysAgo(100)))
                + " (want 1/0/1)"));

        // same question at 20d, where the window compiles
        var m20 = new LinkedHashMap<String, String>();
        m20.put("(ii) temporal before[0ms,20d]", EV + rule("r", "    $t : Tick()\n    $c : Customer()\n"
                + "    not Payment( customer == $c, this before[0ms,20d] $t )", SEND));
        m20.put("(iii) sliding window 20d", TimeDrls.window("20d"));
        m20.forEach((name, body) -> log("P4 noPayment 20d ephemeral | " + name, "none=" + count(body, c, new Tick(NOW_MS))
                + " payment10dAgo=" + count(body, c, new Tick(NOW_MS), new Payment("p", c, "1", daysAgo(10)))
                + " payment30dAgo=" + count(body, c, new Tick(NOW_MS), new Payment("p", c, "1", daysAgo(30)))
                + " (want 1/0/1)"));

        // long-lived: payment arrives at t0, nothing else happens, clock moves on
        for (var e : m20.entrySet()) {
            Object b = tryBuild(e.getValue());
            if (!(b instanceof KieBase base)) { log("P4 noPayment 20d long-lived | " + e.getKey(), String.valueOf(b)); continue; }
            try (S s = new S(base, daysAgo(40))) {
                s.add(c, new Payment("p", c, "1", daysAgo(40)));
                s.add(new Tick(s.now()));
                int f0 = s.fire();
                s.advance(Duration.ofDays(10));
                int f1 = s.fire();
                s.advance(Duration.ofDays(11));
                int f2 = s.fire();
                log("P4 noPayment 20d long-lived | " + e.getKey(), "t0(payment now)=" + f0 + " +10d(no new fact)=" + f1
                        + " +21d(no new fact)=" + f2 + " (window form wants 0/0/1; Tick form needs a new Tick)");
            }
        }
    }

    static final String EVT = "declare Req @role(event) @timestamp(ts) end\ndeclare App @role(event) @timestamp(ts) end\n";

    @Test
    void requestedThenApprovedWithin10Minutes() {
        var m = new LinkedHashMap<String, String>();
        m.put("(i) plain long comparison (no event roles)", rule("r",
                "    $r : Req()\n    $a : App( id == $r.id, ts >= $r.ts, ts <= $r.ts + 600000 )", SEND));
        m.put("(ii) temporal after[0ms,10m]", EVT + rule("r",
                "    $r : Req()\n    $a : App( id == $r.id, this after[0ms,10m] $r )", SEND));
        m.put("(iii) sliding windows 10m", EVT + rule("r",
                "    $r : Req() over window:time(10m)\n    $a : App( id == $r.id ) over window:time(10m)", SEND));
        long t0 = NOW_MS - 60 * MIN;
        m.forEach((name, body) -> {
            // ephemeral snapshot: clock at NOW, events carry past timestamps (an hour ago)
            String eph = "approved+5m=" + count(body, new Req("t1", t0), new App("t1", t0 + 5 * MIN))
                    + " approved+11m=" + count(body, new Req("t1", t0), new App("t1", t0 + 11 * MIN))
                    + " approved-5m=" + count(body, new Req("t1", t0), new App("t1", t0 - 5 * MIN));
            log("P4 req->app 10m ephemeral snapshot an hour later | " + name, eph + " (want 1/0/0)");
            // long-lived, events inserted as they happen
            Object b = tryBuild(body);
            if (!(b instanceof KieBase base)) return;
            String live = "";
            for (long gap : new long[] { 5, 11, -5 }) {
                try (S s = new S(base, NOW)) {
                    int n;
                    if (gap > 0) {
                        s.add(new Req("t1", s.now())); n = s.fire();
                        s.advance(Duration.ofMinutes(gap));
                        s.add(new App("t1", s.now())); n += s.fire();
                    } else {
                        s.add(new App("t1", s.now())); n = s.fire();
                        s.advance(Duration.ofMinutes(-gap));
                        s.add(new Req("t1", s.now())); n += s.fire();
                    }
                    live += " gap" + gap + "m=" + n;
                }
            }
            log("P4 req->app 10m long-lived, real-time inserts | " + name, live + " (want 1/0/0)");
        });
    }

    @Test
    void requestedAndNotApprovedWithin10Minutes_timeout() {
        String temporal = EVT + rule("r", "    $r : Req()\n    not App( id == $r.id, this after[0ms,10m] $r )", SEND);
        String plain = rule("r", "    $now : CloudEvent( time != null )\n"
                + "    $r : Req( ts + 600000 <= $now.getTime().toInstant().toEpochMilli() )\n"
                + "    not App( id == $r.id, ts >= $r.ts, ts <= $r.ts + 600000 )", SEND);
        for (var e : new String[][] { { "(ii) temporal not after[0ms,10m]", temporal }, { "(i) plain comparison vs CloudEvent time", plain } }) {
            String body = e[1];
            log("P4 timeout ephemeral | " + e[0], "req5mAgo,noApp=" + count(body, new Req("t1", NOW_MS - 5 * MIN))
                    + " req11mAgo,noApp=" + count(body, new Req("t1", NOW_MS - 11 * MIN))
                    + " req11mAgo,app+5m=" + count(body, new Req("t1", NOW_MS - 11 * MIN), new App("t1", NOW_MS - 6 * MIN))
                    + " req11mAgo,app+10m30s=" + count(body, new Req("t1", NOW_MS - 11 * MIN), new App("t1", NOW_MS - 30_000))
                    + " (want 0/1/0/1)");
            Object b = tryBuild(body);
            if (!(b instanceof KieBase base)) continue;
            try (S s = new S(base, NOW)) {
                s.add(new Req("t1", s.now()));
                int f0 = s.fire();
                s.advance(Duration.ofMinutes(5));
                int f1 = s.fire();
                s.advance(Duration.ofMinutes(6));
                int f2 = s.fire();
                log("P4 timeout long-lived, clock advance only, no new event | " + e[0], "t0=" + f0 + " +5m=" + f1 + " +11m=" + f2 + " (want 0/0/1)");
            }
            try (S s = new S(base, NOW)) {
                s.add(new Req("t1", s.now()));
                int f0 = s.fire();
                s.advance(Duration.ofMinutes(5));
                s.add(new App("t1", s.now()));
                int f1 = s.fire();
                s.advance(Duration.ofMinutes(6));
                int f2 = s.fire();
                log("P4 timeout long-lived, approved at +5m | " + e[0], "t0=" + f0 + " +5m=" + f1 + " +11m=" + f2 + " (want 0/0/0)");
            }
        }
    }
}
