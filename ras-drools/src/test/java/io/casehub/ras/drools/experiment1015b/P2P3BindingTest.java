package io.casehub.ras.drools.experiment1015b;

import io.casehub.ras.drools.experiment1015.Customer;
import io.casehub.ras.drools.experiment1015.Invoice;
import io.casehub.ras.drools.experiment1015.Payment;
import io.casehub.ras.drools.experiment1015b.Model.Order;
import io.casehub.ras.drools.experiment1015b.Model.Product;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

import static io.casehub.ras.drools.experiment1015b.Probe.*;

/** THROWAWAY (issue 1015 round 2) problems 2 and 3. Observational. */
class P2P3BindingTest {

    static final String OVERDUE = "customer == $c, status == Invoice.Status.OVERDUE";
    static final String SEND_C = "channels[\"out\"].send(\"flag:\" + $c.getId());";

    @Test
    void p2_perSubjectVsPerPair() {
        var c1 = new Customer("c1");
        var c2 = new Customer("c2");
        Object[] facts = { c1, c2,
                new Invoice("i1", c1, "500", Invoice.Status.OVERDUE),
                new Invoice("i2", c1, "15000", Invoice.Status.OVERDUE),
                new Invoice("i3", c1, "20000", Invoice.Status.OVERDUE),
                new Invoice("i4", c2, "99999", Invoice.Status.PAID),
                new Payment("p1", c1, "15000", daysAgo(3)) };

        var m = new LinkedHashMap<String, String>();
        m.put("1 never referenced / bound pattern (round 1)",
                rule("r", "    $c : Customer()\n    $i : Invoice( " + OVERDUE + " )", SEND_C));
        m.put("1 never referenced / exists",
                rule("r", "    $c : Customer()\n    exists Invoice( " + OVERDUE + " )", SEND_C));
        m.put("2 later condition (same fact) / bound",
                rule("r", "    $c : Customer()\n    $i : Invoice( " + OVERDUE + " )\n    Invoice( this == $i, total > 10000B )", SEND_C));
        m.put("2 later condition (same fact) / folded into exists pattern",
                rule("r", "    $c : Customer()\n    exists Invoice( " + OVERDUE + ", total > 10000B )", SEND_C));
        m.put("2 later condition (same fact) / exists( bound and re-match )",
                rule("r", "    $c : Customer()\n    exists ( $i : Invoice( " + OVERDUE + " ) and Invoice( this == $i, total > 10000B ) )", SEND_C));
        m.put("2 later condition (join to payment) / bound",
                rule("r", "    $c : Customer()\n    $i : Invoice( " + OVERDUE + " )\n    $p : Payment( customer == $c, amount == $i.total )", SEND_C));
        m.put("2 later condition (join to payment) / exists( and )",
                rule("r", "    $c : Customer()\n    exists ( $i : Invoice( " + OVERDUE + " ) and Payment( customer == $c, amount == $i.total ) )", SEND_C));
        m.put("2 later condition is any-of / exists( and deMorgan )",
                rule("r", "    $c : Customer()\n    exists ( $i : Invoice( " + OVERDUE + " ) and not ( not ( Invoice( this == $i, total > 10000B ) )"
                        + " and not ( Payment( customer == $c, amount == $i.total ) ) ) )", SEND_C));
        m.put("2 later condition is none-of / exists( and not )",
                rule("r", "    $c : Customer()\n    exists ( $i : Invoice( " + OVERDUE + " ) and not ( Payment( customer == $c, amount == $i.total ) ) )", SEND_C));
        m.put("3 referenced in action / bound",
                rule("r", "    $c : Customer()\n    $i : Invoice( " + OVERDUE + " )",
                        "channels[\"out\"].send(\"notify:\" + $c.getId() + \":\" + $i.getId());"));
        m.put("4 subject not referenced in action either / exists( and )",
                rule("r", "    exists ( $c : Customer() and Invoice( " + OVERDUE + " ) )", "channels[\"out\"].send(\"alert\");"));
        m.forEach((name, body) -> log("P2 " + name, String.valueOf(fireOnce(body, facts))));
        log("P2 DRL exists(and)", "\n" + m.get("2 later condition (join to payment) / exists( and )"));
        log("P2 DRL any-of", "\n" + m.get("2 later condition is any-of / exists( and deMorgan )"));
    }

    static final String ORDERED_P = "exists Order( customer == %s, product == $p )";

    static Object[] orders(int nCustomersOrderingP) {
        var p = new Product("widget");
        var q = new Product("gadget");
        var facts = new ArrayList<Object>(List.of(p, q));
        for (int k = 1; k <= 4; k++) {
            var c = new Customer("c" + k);
            facts.add(c);
            facts.add(new Order("o" + k, c, k <= nCustomersOrderingP ? p : q, "10", daysAgo(k)));
            if (k == 1) facts.add(new Order("o1b", c, p, "10", daysAgo(9)));
        }
        return facts.toArray();
    }

    @Test
    void p3_sameTypeEntities() {
        String send2 = "channels[\"out\"].send($a.getId() + \",\" + $b.getId());";
        String send3 = "channels[\"out\"].send($a.getId() + \",\" + $b.getId() + \",\" + $c.getId());";
        String send4 = "channels[\"out\"].send($a.getId() + \",\" + $b.getId() + \",\" + $c.getId() + \",\" + $d.getId());";
        String ex = "    " + ORDERED_P.formatted("$a") + "\n    " + ORDERED_P.formatted("$b") + "\n";
        String ex3 = ex + "    " + ORDERED_P.formatted("$c") + "\n";
        String ex4 = ex3 + "    " + ORDERED_P.formatted("$d") + "\n";

        var m = new LinkedHashMap<String, String>();
        m.put("pair   no constraint          ", rule("r", "    $p : Product()\n    $a : Customer()\n    $b : Customer()\n" + ex, send2));
        m.put("pair   this != $a             ", rule("r", "    $p : Product()\n    $a : Customer()\n    $b : Customer( this != $a )\n" + ex, send2));
        m.put("pair   id > $a.id             ", rule("r", "    $p : Product()\n    $a : Customer()\n    $b : Customer( id > $a.id )\n" + ex, send2));
        m.put("triple this != (3 constraints)", rule("r", "    $p : Product()\n    $a : Customer()\n    $b : Customer( this != $a )\n"
                + "    $c : Customer( this != $a, this != $b )\n" + ex3, send3));
        m.put("triple id > chain (2)         ", rule("r", "    $p : Product()\n    $a : Customer()\n    $b : Customer( id > $a.id )\n"
                + "    $c : Customer( id > $b.id )\n" + ex3, send3));
        m.put("quad   this != (6 constraints)", rule("r", "    $p : Product()\n    $a : Customer()\n    $b : Customer( this != $a )\n"
                + "    $c : Customer( this != $a, this != $b )\n    $d : Customer( this != $a, this != $b, this != $c )\n" + ex4, send4));
        m.put("quad   id > chain (3)         ", rule("r", "    $p : Product()\n    $a : Customer()\n    $b : Customer( id > $a.id )\n"
                + "    $c : Customer( id > $b.id )\n    $d : Customer( id > $c.id )\n" + ex4, send4));
        m.put("count  collectSet size >= 3   ", rule("r", "    $p : Product()\n"
                + "    accumulate( Order( product == $p, $cust : customer ); $set : collectSet( $cust ); $set.size() >= 3 )",
                "channels[\"out\"].send($p.getName() + \" by \" + $set.size());"));
        m.put("count  collectSet + eval      ", rule("r", "    $p : Product()\n"
                + "    accumulate( Order( product == $p, $cust : customer ); $set : collectSet( $cust ) )\n    eval( $set.size() >= 3 )",
                "channels[\"out\"].send($p.getName() + \" by \" + $set.size());"));
        m.put("count  Set(size>=3) from accumulate", rule("r", "    $p : Product()\n"
                + "    $set : java.util.Set( size >= 3 ) from accumulate( Order( product == $p, $cust : customer ), collectSet( $cust ) )",
                "channels[\"out\"].send($p.getName() + \" by \" + $set.size());"));
        m.put("count  count(Customer with exists Order) >= 3", rule("r", "    $p : Product()\n"
                + "    accumulate( $cu : Customer() and exists Order( customer == $cu, product == $p ); $n : count( $cu ); $n >= 3 )",
                "channels[\"out\"].send($p.getName() + \" by \" + $n);"));
        m.forEach((name, body) -> {
            Object three = fireOnce(body, orders(3));
            Object four = fireOnce(body, orders(4));
            Object two = fireOnce(body, orders(2));
            log("P3 " + name, "2 customers ordered=" + size(two) + " 3 ordered=" + size(three) + " 4 ordered=" + size(four)
                    + " | distinct-after-sorting-ids(3)=" + dedup(three) + " (4)=" + dedup(four)
                    + (three instanceof List<?> l && l.size() <= 6 ? " | 3: " + l : ""));
        });
        log("P3 DRL triple chain", "\n" + m.get("triple id > chain (2)         "));
        log("P3 DRL count", "\n" + m.get("count  collectSet size >= 3   "));
    }

    static String size(Object o) { return o instanceof List<?> l ? String.valueOf(l.size()) : String.valueOf(o); }

    /** Alternative to ordering: dedup on a key built from the sorted ids. */
    static String dedup(Object o) {
        if (!(o instanceof List<?> l)) return "n/a";
        var set = new HashSet<String>();
        for (Object x : l) {
            String[] ids = String.valueOf(x).split(",");
            Arrays.sort(ids);
            set.add(String.join(",", ids));
        }
        return String.valueOf(set.size());
    }

    @Test
    void p3_asymmetricRoles() {
        // "customer A's payment equals customer B's invoice total" — roles are not interchangeable
        String send = "channels[\"out\"].send($a.getId() + \" paid what \" + $b.getId() + \" owes\");";
        String tail = "    $pay : Payment( customer == $a )\n    $inv : Invoice( customer == $b, total == $pay.amount )";
        String neq = rule("r", "    $a : Customer()\n    $b : Customer( this != $a )\n" + tail, send);
        String ord = rule("r", "    $a : Customer()\n    $b : Customer( id > $a.id )\n" + tail, send);
        var c1 = new Customer("c1");
        var c2 = new Customer("c2");
        Object[] payerLow = { c1, c2, new Payment("p", c1, "100", daysAgo(1)), new Invoice("i", c2, "100.00", Invoice.Status.PENDING) };
        Object[] payerHigh = { c1, c2, new Payment("p", c2, "100", daysAgo(1)), new Invoice("i", c1, "100.00", Invoice.Status.PENDING) };
        log("P3 asymmetric this != $a", "payer=c1: " + fireOnce(neq, payerLow) + " payer=c2: " + fireOnce(neq, payerHigh));
        log("P3 asymmetric id > $a.id", "payer=c1: " + fireOnce(ord, payerLow) + " payer=c2: " + fireOnce(ord, payerHigh));

        // "two different customers have overdue invoices with the same total"
        String sendI = "channels[\"out\"].send($a.getId() + \",\" + $b.getId());";
        String inv = "    $i1 : Invoice( customer == $a, status == Invoice.Status.OVERDUE )\n"
                + "    $i2 : Invoice( customer == $b, status == Invoice.Status.OVERDUE, total == $i1.total )";
        String sNeq = rule("r", "    $a : Customer()\n    $b : Customer( this != $a )\n" + inv, sendI);
        String sOrd = rule("r", "    $a : Customer()\n    $b : Customer( id > $a.id )\n" + inv, sendI);
        String sOrdExists = rule("r", "    $a : Customer()\n    $b : Customer( id > $a.id )\n"
                + "    exists ( $i1 : Invoice( customer == $a, status == Invoice.Status.OVERDUE )"
                + " and Invoice( customer == $b, status == Invoice.Status.OVERDUE, total == $i1.total ) )", sendI);
        Object[] same = { c1, c2,
                new Invoice("i1", c1, "100", Invoice.Status.OVERDUE), new Invoice("i2", c2, "100.00", Invoice.Status.OVERDUE),
                new Invoice("i3", c1, "70", Invoice.Status.OVERDUE), new Invoice("i4", c2, "70", Invoice.Status.OVERDUE) };
        log("P3 sameTotal this != $a (2 matching invoice pairs)", String.valueOf(fireOnce(sNeq, same)));
        log("P3 sameTotal id > $a.id (2 matching invoice pairs)", String.valueOf(fireOnce(sOrd, same)));
        log("P3 sameTotal id > $a.id + exists over invoices", String.valueOf(fireOnce(sOrdExists, same)));
    }
}
