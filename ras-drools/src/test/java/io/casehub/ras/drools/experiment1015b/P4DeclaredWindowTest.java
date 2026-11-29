package io.casehub.ras.drools.experiment1015b;

import io.casehub.ras.drools.experiment1015.Customer;
import io.casehub.ras.drools.experiment1015.Payment;
import org.junit.jupiter.api.Test;
import org.kie.api.KieBase;

import java.time.Duration;

import static io.casehub.ras.drools.experiment1015b.Probe.*;

/** THROWAWAY (issue 1015 round 2) problem 4 follow-up: the DECLARED window compiles at 90d — does it behave? */
class P4DeclaredWindowTest {

    static String declared(String w) {
        return TimeDrls.DECL + "declare window Recent\n    Payment() over window:time(" + w + ")\nend\n"
                + rule("dw", "    $c : Customer()\n    not ( Payment( customer == $c ) from window Recent )", TimeDrls.SEND);
    }

    @Test
    void declaredWindow90d() {
        var c = new Customer("c1");
        String body = declared("90d");
        log("P4 noPayment 90d ephemeral | (iii') declared window 90d", "none=" + count(body, c)
                + " payment10dAgo=" + count(body, c, new Payment("p", c, "1", daysAgo(10)))
                + " payment100dAgo=" + count(body, c, new Payment("p", c, "1", daysAgo(100))) + " (want 1/0/1)");
        Object b = tryBuild(body);
        if (b instanceof KieBase base) {
            try (S s = new S(base, daysAgo(200))) {
                s.add(c, new Payment("p", c, "1", daysAgo(200)));
                int f0 = s.fire();
                s.advance(Duration.ofDays(80));
                int f1 = s.fire();
                s.advance(Duration.ofDays(11));
                int f2 = s.fire();
                log("P4 noPayment 90d long-lived | (iii') declared window 90d", "t0(payment now)=" + f0 + " +80d=" + f1 + " +91d=" + f2 + " (want 0/0/1)");
            }
        }
        log("P4 DRL declared window", "\n" + body);
    }
}
