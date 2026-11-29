package io.casehub.ras.drools.experiment1015b;

import java.util.LinkedHashMap;
import java.util.Map;

/** THROWAWAY (issue 1015 round 2) problem 4: DRL variants for the duration-limit matrix. */
public final class TimeDrls {
    private TimeDrls() {}

    static final String SEND = "channels[\"out\"].send(\"fired\");";
    static final String DECL = "declare Payment @role(event) @timestamp(dateMillis) end\n";

    public static String window(String w) {
        return DECL + Probe.rule("w", "    $c : Customer()\n    not ( Payment( customer == $c ) over window:time(" + w + ") )", SEND);
    }

    public static String temporal(String constraint) {
        return DECL + Probe.rule("t", "    $p1 : Payment()\n    $p2 : Payment( " + constraint + " )", SEND);
    }

    public static String expires(String d) {
        return "declare Payment @role(event) @timestamp(dateMillis) @expires(" + d + ") end\n"
                + Probe.rule("x", "    $p1 : Payment()", SEND);
    }

    public static String timer(String t) {
        return "rule \"tm\"\ntimer( " + t + " )\nwhen\n    $c : Customer()\nthen\n    " + SEND + "\nend\n";
    }

    /** name -> body (without package / imports). */
    public static Map<String, String> variants() {
        var m = new LinkedHashMap<String, String>();
        for (String w : new String[] { "20d", "24d", "24d20h31m23s647ms", "24d20h31m23s648ms", "25d", "90d", "2160h",
                "129600m", "7776000s", "7776000000ms", "7776000000", "7776000000L", "2147483647", "2147483648" }) {
            m.put("window:time(" + w + ")", window(w));
        }
        m.put("declared window 90d", DECL + "declare window Recent\n    Payment() over window:time(90d)\nend\n"
                + Probe.rule("dw", "    $c : Customer()\n    not ( Payment( customer == $c ) from window Recent )", SEND));
        m.put("window:length(5)", DECL + Probe.rule("wl", "    $c : Customer()\n    not ( Payment( customer == $c ) over window:length(5) )", SEND));
        for (String t : new String[] { "this after[0s,20d] $p1", "this after[0s,90d] $p1", "this after[0s,2160h] $p1",
                "this before[0s,90d] $p1", "this after[90d] $p1", "this after[1d,400d] $p1",
                "this meets[90d] $p1", "this coincides[90d] $p1" }) {
            m.put(t, temporal(t));
        }
        m.put("@expires(20d)", expires("20d"));
        m.put("@expires(90d)", expires("90d"));
        m.put("timer(int: 20d)", timer("int: 20d"));
        m.put("timer(int: 90d)", timer("int: 90d"));
        m.put("timer(int: 90d 90d)", timer("int: 90d 90d"));
        return m;
    }

    /** The minimal reproducer, verbatim. */
    public static final String REPRODUCER = """
            package repro;

            declare Ping
                @role( event )
                id : String
            end

            rule "window over 24.8 days"
            when
                not ( Ping() over window:time( 25d ) )
            then
            end
            """;
}
