package io.casehub.ras.drools.experiment1015b;

import io.casehub.ras.drools.experiment1015.Customer;
import io.casehub.ras.drools.experiment1015.Invoice;
import io.casehub.ras.drools.experiment1015.Payment;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.casehub.ras.drools.experiment1015b.Probe.*;

/** THROWAWAY (issue 1015 round 2) problem 1: firing once per true or-branch. Observational. */
class P1OrFiringTest {

    static final String PRE = """
                $now : CloudEvent( time != null )
                $c : Customer()
                $i : Invoice( customer == $c, status == Invoice.Status.OVERDUE )
            """;
    static final String RECENT = "customer == $c, date.isAfter($now.getTime().toInstant().minus(java.time.Duration.ofDays(90)))";
    static final String A = "Invoice( this == $i, total > 10000B )";
    static final String B = "not Payment( " + RECENT + " )";
    static final String C = "exists Invoice( customer == $c, status == Invoice.Status.PENDING )";
    static final String P = "Payment( customer == $c, amount < 50B )";
    static final String THEN = "channels[\"out\"].send(\"escalate:\" + $c.getId());";

    static String r(String tail) { return rule("r", PRE + "    " + tail, THEN); }

    static Map<String, String> flat() {
        var m = new LinkedHashMap<String, String>();
        m.put("split        ", r("( " + A + " or " + B + " )"));
        m.put("a exists(or) ", r("exists ( " + A + " or " + B + " )"));
        m.put("c accumulate ", r("accumulate( Payment( " + RECENT + " ); $n : count() )\n"
                + "    Invoice( this == $i, total > 10000B || $n == 0 )"));
        m.put("c eval       ", r("accumulate( Payment( " + RECENT + " ); $n : count() )\n"
                + "    eval( $i.getTotal().compareTo(new java.math.BigDecimal(\"10000\")) > 0 || $n.intValue() == 0 )"));
        m.put("e1 deMorgan  ", r("not ( not ( " + A + " ) and not ( " + B + " ) )"));
        m.put("e2 insLogical", """
                declare Hit
                    rule : String @key
                    cust : Customer @key
                    inv : Invoice @key
                end
                """ + rule("r_b1", PRE + "    " + A, "insertLogical(new Hit(\"r\", $c, $i));")
                + rule("r_b2", PRE + "    " + B, "insertLogical(new Hit(\"r\", $c, $i));")
                + rule("r", "    Hit( rule == \"r\", $c : cust, $i : inv )", THEN));
        return m;
    }

    @Test
    void flatAnyOf() {
        var c = new Customer("c1");
        Object[] s0 = { c, new Invoice("i1", c, "500", Invoice.Status.OVERDUE), new Payment("p1", c, "100", daysAgo(10)) };
        Object[] s1a = { c, new Invoice("i1", c, "15000", Invoice.Status.OVERDUE), new Payment("p1", c, "100", daysAgo(10)) };
        Object[] s1b = { c, new Invoice("i1", c, "500", Invoice.Status.OVERDUE) };
        Object[] s2 = { c, new Invoice("i1", c, "15000", Invoice.Status.OVERDUE) };
        Object[] s2old = { c, new Invoice("i1", c, "15000", Invoice.Status.OVERDUE), new Payment("p1", c, "100", daysAgo(100)) };
        flat().forEach((name, body) -> log("P1 flat " + name,
                "0true=" + count(body, s0) + " 1true(A)=" + count(body, s1a) + " 1true(B:not)=" + count(body, s1b)
                        + " 2true=" + count(body, s2) + " 2true(payment 100d old)=" + count(body, s2old)));
        // (d) keep the split, dedup on the action key
        Object fired = fireOnce(flat().get("split        "), s2);
        log("P1 flat d dedup     ", "2true raw=" + fired + " distinct=" + (fired instanceof List<?> l ? new HashSet<>(l).size() : -1));
        log("P1 DRL e1", "\n" + flat().get("e1 deMorgan  "));
        log("P1 DRL e2", "\n" + flat().get("e2 insLogical"));
    }

    /** (b) all branches constrain the same already-bound fact. */
    @Test
    void sameFactBranches() {
        String pre = "    $c : Customer()\n    $i : Invoice( customer == $c )\n";
        String split = rule("r", pre + "    ( Invoice( this == $i, total > 10000B ) or Invoice( this == $i, status == Invoice.Status.OVERDUE ) )", THEN);
        String single = rule("r", pre + "    Invoice( this == $i, total > 10000B || status == Invoice.Status.OVERDUE )", THEN);
        String folded = rule("r", "    $c : Customer()\n    $i : Invoice( customer == $c, total > 10000B || status == Invoice.Status.OVERDUE )", THEN);
        var c = new Customer("c1");
        Object[] s0 = { c, new Invoice("i1", c, "500", Invoice.Status.PENDING) };
        Object[] s1 = { c, new Invoice("i1", c, "500", Invoice.Status.OVERDUE) };
        Object[] s2 = { c, new Invoice("i1", c, "15000", Invoice.Status.OVERDUE) };
        for (var e : Map.of("split", split, "b single pattern ||", single, "b folded into binding pattern", folded).entrySet()) {
            log("P1 sameFact " + e.getKey(), "0true=" + count(e.getValue(), s0) + " 1true=" + count(e.getValue(), s1)
                    + " 2true=" + count(e.getValue(), s2));
        }
    }

    @Test
    void nested() {
        var c = new Customer("c1");
        Invoice small = new Invoice("i1", c, "500", Invoice.Status.OVERDUE);
        Invoice big = new Invoice("i1", c, "15000", Invoice.Status.OVERDUE);
        Invoice pending = new Invoice("i2", c, "1", Invoice.Status.PENDING);
        Payment recent = new Payment("p1", c, "100", daysAgo(10));

        // any(A, any(B, C))
        var n1 = new LinkedHashMap<String, String>();
        n1.put("split   ", r("( " + A + " or ( " + B + " or " + C + " ) )"));
        n1.put("exists  ", r("exists ( " + A + " or ( " + B + " or " + C + " ) )"));
        n1.put("deMorgan", r("not ( not ( " + A + " ) and not ( not ( not ( " + B + " ) and not ( " + C + " ) ) ) )"));
        n1.forEach((name, body) -> log("P1 any(A,any(B,C)) " + name,
                "none=" + count(body, c, small, recent)
                        + " A=" + count(body, c, big, recent)
                        + " C=" + count(body, c, small, recent, pending)
                        + " B+C=" + count(body, c, small, pending)
                        + " A+B+C=" + count(body, c, big, pending)));

        // any(A, all(B, C))
        var n2 = new LinkedHashMap<String, String>();
        n2.put("split   ", r("( " + A + " or ( " + B + " and " + C + " ) )"));
        n2.put("exists  ", r("exists ( " + A + " or ( " + B + " and " + C + " ) )"));
        n2.put("deMorgan", r("not ( not ( " + A + " ) and not ( " + B + " and " + C + " ) )"));
        n2.forEach((name, body) -> log("P1 any(A,all(B,C)) " + name,
                "none=" + count(body, c, small, recent)
                        + " A=" + count(body, c, big, recent)
                        + " Bonly=" + count(body, c, small)
                        + " B+C=" + count(body, c, small, pending)
                        + " A+B+C=" + count(body, c, big, pending)));
        log("P1 DRL nested deMorgan any(A,all(B,C))", "\n" + n2.get("deMorgan"));

        // branch that matches several facts: any(A, "the customer has a payment under $50")
        var n3 = new LinkedHashMap<String, String>();
        n3.put("split   ", r("( " + A + " or " + P + " )"));
        n3.put("exists  ", r("exists ( " + A + " or " + P + " )"));
        n3.put("deMorgan", r("not ( not ( " + A + " ) and not ( " + P + " ) )"));
        n3.forEach((name, body) -> log("P1 any(A,payment<50 x3) " + name,
                "none=" + count(body, c, small)
                        + " 3smallPayments=" + count(body, c, small, new Payment("p1", c, "10", daysAgo(1)),
                        new Payment("p2", c, "11", daysAgo(1)), new Payment("p3", c, "12", daysAgo(1)))
                        + " A+3smallPayments=" + count(body, c, big, new Payment("p1", c, "10", daysAgo(1)),
                        new Payment("p2", c, "11", daysAgo(1)), new Payment("p3", c, "12", daysAgo(1)))));
    }
}
