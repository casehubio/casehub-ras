package io.casehub.ras.drools.experiment1015b;

import io.casehub.ras.drools.experiment1015b.Model.App;
import io.casehub.ras.drools.experiment1015b.Model.Ev;
import io.casehub.ras.drools.experiment1015b.Model.Req;
import org.junit.jupiter.api.Test;
import org.kie.api.KieBase;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

import static io.casehub.ras.drools.experiment1015b.Probe.*;

/** THROWAWAY (issue 1015 round 2) problem 6: "A or B, then C within 10 minutes, no D in between". Exploratory. */
class P6SequenceTest {

    static final String DECL = "declare Ev @role(event) @timestamp(ts) end\n";

    /** steps: "A@0", "D@2", "C@5" ... minutes from start; inserted in time order with the clock advanced. */
    static String run(String body, boolean realTime, String... steps) {
        Object b = tryBuild(body);
        if (!(b instanceof KieBase base)) return String.valueOf(b);
        long start = NOW.toEpochMilli();
        if (!realTime) {
            // ephemeral snapshot taken 30 minutes after start
            try (S s = new S(base, NOW.plus(Duration.ofMinutes(30)))) {
                for (String st : steps) s.add(ev(st, start));
                s.fire();
                return s.out.toString();
            }
        }
        try (S s = new S(base, NOW)) {
            long at = 0;
            for (String st : steps) {
                long m = Long.parseLong(st.substring(st.indexOf('@') + 1));
                s.advance(Duration.ofMinutes(m - at));
                at = m;
                s.add(ev(st, start));
                s.fire();
            }
            s.advance(Duration.ofMinutes(30));
            s.fire();
            return s.out.toString();
        }
    }

    static Object ev(String step, long start) {
        String kind = step.substring(0, step.indexOf('@'));
        long ts = start + Long.parseLong(step.substring(step.indexOf('@') + 1)) * 60_000L;
        return switch (kind) {
            case "REQ" -> new Req("k", ts);
            case "APP" -> new App("k", ts);
            default -> new Ev(kind, "k", ts);
        };
    }

    @Test
    void sequence() {
        var m = new LinkedHashMap<String, String>();
        m.put("V1 per start event (single type, || in pattern)", DECL + rule("seq", """
                    $s : Ev( kind == "A" || kind == "B" )
                    $c : Ev( kind == "C", key == $s.key, this after[0ms,10m] $s )
                    not Ev( kind == "D", key == $s.key, this after $s, this before $c )""",
                "channels[\"out\"].send($s.getKind() + \"->C\");"));
        m.put("V2 per start event (pattern-level or, same binding)", DECL + rule("seq", """
                    ( $s : Ev( kind == "A" ) or $s : Ev( kind == "B" ) )
                    $c : Ev( kind == "C", key == $s.key, this after[0ms,10m] $s )
                    not Ev( kind == "D", key == $s.key, this after $s, this before $c )""",
                "channels[\"out\"].send($s.getKind() + \"->C\");"));
        m.put("V3 once per C (exists over start)", DECL + rule("seq", """
                    $c : Ev( kind == "C" )
                    exists ( $s : Ev( kind == "A" || kind == "B", key == $c.key, this before[0ms,10m] $c )
                             and not Ev( kind == "D", key == $c.key, this after $s, this before $c ) )""",
                "channels[\"out\"].send(\"seq->C\");"));
        m.put("V4 once per C (exists over or of two patterns)", DECL + rule("seq", """
                    $c : Ev( kind == "C" )
                    exists ( ( $s : Ev( kind == "A", key == $c.key, this before[0ms,10m] $c )
                               and not Ev( kind == "D", key == $c.key, this after $s, this before $c ) )
                             or
                             ( $s2 : Ev( kind == "B", key == $c.key, this before[0ms,10m] $c )
                               and not Ev( kind == "D", key == $c.key, this after $s2, this before $c ) ) )""",
                "channels[\"out\"].send(\"seq->C\");"));
        m.put("V5 start events of two different classes, or with same binding",
                DECL + "declare Req @role(event) @timestamp(ts) end\ndeclare App @role(event) @timestamp(ts) end\n" + rule("seq", """
                    ( $s : Req() or $s : App() )
                    $c : Ev( kind == "C", this after[0ms,10m] $s )
                    not Ev( kind == "D", this after $s, this before $c )""",
                        "channels[\"out\"].send($s.getClass().getSimpleName() + \"->C\");"));

        String[][] scenarios = {
                { "A@0", "C@5" }, { "A@0", "D@2", "C@5" }, { "A@0", "C@11" }, { "A@0", "B@1", "C@5" },
                { "A@0", "D@2", "B@3", "C@5" }, { "C@0", "A@1" }, { "A@0", "C@5", "D@6" } };
        String[] want = { "1", "0", "0", "V1/V2: 2, V3/V4: 1", "1", "0", "1" };
        m.forEach((name, body) -> {
            if (name.startsWith("V5")) return;
            var sb = new StringBuilder();
            for (int k = 0; k < scenarios.length; k++) {
                sb.append("\n      ").append(List.of(scenarios[k])).append(" real-time=").append(run(body, true, scenarios[k]))
                        .append(" snapshot=").append(run(body, false, scenarios[k])).append(" (want ").append(want[k]).append(")");
            }
            log("P6 " + name, sb.toString());
        });
        String v5 = m.get("V5 start events of two different classes, or with same binding");
        var sb = new ArrayList<String>();
        sb.add("REQ,C+5 -> " + run(v5, true, "REQ@0", "C@5"));
        sb.add("REQ,APP,C+5 -> " + run(v5, true, "REQ@0", "APP@1", "C@5"));
        sb.add("REQ,D,C -> " + run(v5, true, "REQ@0", "D@2", "C@5"));
        log("P6 V5 two classes", sb.toString());
        log("P6 DRL V3", "\n" + m.get("V3 once per C (exists over start)"));
    }
}
