package io.casehub.ras.drools.experiment1015;

import io.cloudevents.CloudEvent;
import org.drools.model.Model;
import org.drools.model.Rule;
import org.drools.model.Variable;
import org.drools.model.impl.ModelImpl;
import org.drools.modelcompiler.KieBaseBuilder;
import org.junit.jupiter.api.Test;
import org.kie.api.KieBase;
import org.kie.api.KieServices;
import org.kie.api.conf.EventProcessingOption;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.conf.ClockTypeOption;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.drools.model.DSL.declarationOf;
import static org.drools.model.DSL.not;
import static org.drools.model.DSL.on;
import static org.drools.model.DSL.or;
import static org.drools.model.PatternDSL.pattern;
import static org.drools.model.PatternDSL.rule;

/**
 * THROWAWAY experiment (issue 1015) side probe: is the Drools 10.1.0 executable-model fluent API
 * usable for the example rule without any DRL text? (Hand-written, not driven from the tree.)
 */
class RuleApiProbeTest {

    @Test
    void exampleRuleViaFluentApi() {
        Variable<CloudEvent> now = declarationOf(CloudEvent.class);
        Variable<Customer> c = declarationOf(Customer.class);
        Variable<Invoice> inv = declarationOf(Invoice.class);
        Variable<Invoice> inv2 = declarationOf(Invoice.class);
        Variable<Payment> pay = declarationOf(Payment.class);
        BigDecimal limit = new BigDecimal("10000");

        Rule rule = rule("api-probe").build(
                pattern(now),
                pattern(c),
                pattern(inv)
                        .expr("e1", c, (i, cu) -> i.getCustomer() == cu)
                        .expr("e2", i -> i.getStatus() == Invoice.Status.OVERDUE),
                or(
                        pattern(inv2)
                                .expr("e3", inv, (a, b) -> a == b)
                                .expr("e4", i -> i.getTotal().compareTo(limit) > 0),
                        not(pattern(pay)
                                .expr("e5", c, (p, cu) -> p.getCustomer() == cu)
                                .expr("e6", now, (p, n) -> p.getDate().isAfter(
                                        n.getTime().toInstant().minus(Duration.ofDays(90)))))
                ),
                on(c).execute((drools, cu) -> drools.getChannel("results").send("escalate:" + cu.getId()))
        );
        Model model = new ModelImpl().addRule(rule);
        KieBase base = KieBaseBuilder.createKieBaseFromModel(model, EventProcessingOption.STREAM);

        var c1 = new Customer("c1");
        assertThat(fire(base, c1, new Invoice("i1", c1, "15000", Invoice.Status.OVERDUE),
                new Payment("p1", c1, "10", Experiment1015Test.daysAgo(10)))).containsExactly("escalate:c1");
        assertThat(fire(base, c1, new Invoice("i1", c1, "500", Invoice.Status.OVERDUE))).containsExactly("escalate:c1");
        assertThat(fire(base, c1, new Invoice("i1", c1, "500", Invoice.Status.OVERDUE),
                new Payment("p1", c1, "10", Experiment1015Test.daysAgo(10)))).isEmpty();
        assertThat(fire(base, c1, new Invoice("i1", c1, "10000", Invoice.Status.OVERDUE),
                new Payment("p1", c1, "10", Experiment1015Test.daysAgo(10)))).isEmpty();
        assertThat(fire(base, c1, new Invoice("i1", c1, "15000", Invoice.Status.PENDING))).isEmpty();
        System.out.println("EXP1015 fluent API probe: built and ran without DRL text");
    }

    private static List<Object> fire(KieBase base, Object... facts) {
        var ksc = KieServices.Factory.get().newKieSessionConfiguration();
        ksc.setOption(ClockTypeOption.PSEUDO);
        KieSession session = base.newKieSession(ksc, null);
        List<Object> sent = new ArrayList<>();
        session.registerChannel("results", sent::add);
        session.insert(Experiment1015Test.event());
        for (Object f : facts) session.insert(f);
        session.fireAllRules();
        session.dispose();
        return sent;
    }
}
