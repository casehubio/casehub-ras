package io.casehub.ras.drools.experiment1015b;

import io.casehub.ras.api.SituationContext;
import io.casehub.ras.drools.ClockMode;
import io.casehub.ras.drools.DroolsGanglion;
import io.casehub.ras.drools.DroolsGanglionConfig;
import io.casehub.ras.drools.DroolsObjectExtractor;
import io.casehub.ras.drools.InMemoryDroolsSessionStore;
import io.casehub.ras.drools.ResultCollectionStrategy;
import io.casehub.ras.drools.SessionMode;
import io.casehub.ras.drools.experiment1015.Customer;
import io.casehub.ras.drools.experiment1015.Invoice;
import io.casehub.ras.drools.experiment1015b.Model.ActionCall;
import io.cloudevents.CloudEvent;
import org.junit.jupiter.api.Test;
import org.kie.api.KieBase;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

import static io.casehub.ras.drools.experiment1015b.Probe.*;

/** THROWAWAY (issue 1015 round 2) problem 5: actions leaving the ganglion. Observational. */
class P5ActionsTest {

    static final String WHEN = "    $c : Customer()\n    $i : Invoice( customer == $c, status == Invoice.Status.OVERDUE )";

    static Object[] facts() {
        var c1 = new Customer("c1");
        var c2 = new Customer("c2");
        return new Object[] { c1, c2, new Invoice("i1", c1, "500", Invoice.Status.OVERDUE),
                new Invoice("i2", c2, "700", Invoice.Status.OVERDUE) };
    }

    /**
     * Convention under test: ONE DetectionResult per firing; one evidence entry per action;
     * key = "action/<rule>/<index>/<name>/<arg>/<arg>..." ; value = List.of(name, arg, arg...).
     */
    static final String EVIDENCE_THEN = """
            channels["results"].send(new DetectionResult("g5", 1.0, DetectionSignal.DETECTED, Map.of(
                    "action/two/0/escalate/" + $c.getId() + "/collections", List.of("escalate", $c.getId(), "collections"),
                    "action/two/1/notify/" + $c.getId() + "/" + $i.getId(), List.of("notify", $c.getId(), $i.getId()))));""";

    static Object viaGanglion(String drl, ResultCollectionStrategy strategy) {
        try {
            var config = new DroolsGanglionConfig("g5", Set.of("billing.snapshot"), SessionMode.EPHEMERAL, ClockMode.PSEUDO,
                    List.of(), List.of(drl), strategy);
            DroolsObjectExtractor ex = new DroolsObjectExtractor() {
                @Override public Set<String> handledEventTypes() { return Set.of("billing.snapshot"); }
                @Override public List<Object> extract(CloudEvent event) { return List.of(facts()); }
            };
            var g = new DroolsGanglion(config, new InMemoryDroolsSessionStore(), List.of(ex));
            var r = g.detect(event(), SituationContext.initial("sit-1", "key-1", "tenant-a", NOW));
            return r.signal() + " " + new TreeMap<>(r.evidence());
        } catch (Throwable t) {
            return "FAILED: " + t;
        }
    }

    @Test
    void a_evidenceConvention_allStrategies() {
        String drl = drl(rule("two", WHEN, EVIDENCE_THEN));
        for (var s : ResultCollectionStrategy.values()) {
            log("P5 (a) evidence convention, 2 firings x 2 actions | " + s, String.valueOf(viaGanglion(drl, s)));
        }
        // the same action from two firings (or-split) collapses under ACCUMULATE because the key is the action
        String split = drl(rule("two", WHEN + "\n    ( Invoice( this == $i, total > 100B ) or Invoice( this == $i, total > 200B ) )", EVIDENCE_THEN));
        log("P5 (a) or-split duplicate firings | ACCUMULATE", String.valueOf(viaGanglion(split, ResultCollectionStrategy.ACCUMULATE)));
        // all actions of the session under ONE key -> ACCUMULATE overwrites
        String oneKey = drl(rule("two", WHEN, """
                channels["results"].send(new DetectionResult("g5", 1.0, DetectionSignal.DETECTED, Map.of(
                        "actions", List.of(List.of("escalate", $c.getId(), "collections"), List.of("notify", $c.getId(), $i.getId())))));"""));
        log("P5 (a') single 'actions' key per firing | ACCUMULATE", String.valueOf(viaGanglion(oneKey, ResultCollectionStrategy.ACCUMULATE)));
        log("P5 DRL (a)", "\n" + drl);
    }

    @Test
    void b_unmodifiedGanglion_secondChannelOrGlobal() {
        String chan = drl(rule("two", WHEN, "channels[\"actions\"].send(new ActionCall(\"two\", 0, \"escalate\", List.of($c.getId(), \"collections\")));"));
        log("P5 (b) channels[\"actions\"] through UNMODIFIED ganglion", String.valueOf(viaGanglion(chan, ResultCollectionStrategy.ACCUMULATE)));
        String glob = drl("global java.util.List actions;\n" + rule("two", WHEN,
                "actions.add(new ActionCall(\"two\", 0, \"escalate\", List.of($c.getId(), \"collections\")));"));
        log("P5 (b) global 'actions' through UNMODIFIED ganglion", String.valueOf(viaGanglion(glob, ResultCollectionStrategy.ACCUMULATE)));
    }

    static final String TWO_CALLS = """
            %1$s(new ActionCall("two", 0, "escalate", List.of($c.getId(), "collections")));
                %1$s(new ActionCall("two", 1, "notify", List.of($c.getId(), $i.getId())));""";

    @Test
    void b_c_rawSession() {
        // (b1) second channel
        String chan = rule("two", WHEN, TWO_CALLS.formatted("channels[\"actions\"].send"));
        Object b = tryBuild(chan);
        if (b instanceof KieBase base) {
            try (S s = new S(base, NOW)) {
                List<Object> actions = new ArrayList<>();
                s.ks.registerChannel("actions", actions::add);
                s.add(facts());
                s.ks.fireAllRules();
                log("P5 (b1) second channel, raw session", String.valueOf(actions));
            }
        } else log("P5 (b1) second channel", String.valueOf(b));

        // (b2) global list
        String glob = "global java.util.List actions;\n" + rule("two", WHEN, TWO_CALLS.formatted("actions.add"));
        b = tryBuild(glob);
        if (b instanceof KieBase base) {
            try (S s = new S(base, NOW)) {
                List<Object> actions = new ArrayList<>();
                s.ks.setGlobal("actions", actions);
                s.add(facts());
                s.ks.fireAllRules();
                log("P5 (b2) global list, raw session", String.valueOf(actions));
            }
        } else log("P5 (b2) global list", String.valueOf(b));

        // (c) insert Action facts, collect after fireAllRules
        String ins = rule("two", WHEN, TWO_CALLS.formatted("insert"));
        b = tryBuild(ins);
        if (b instanceof KieBase base) {
            try (S s = new S(base, NOW)) {
                s.add(facts());
                s.ks.fireAllRules();
                var collected = new ArrayList<Object>(s.ks.getObjects(o -> o instanceof ActionCall));
                log("P5 (c) inserted facts, getObjects order", String.valueOf(collected));
                // long-lived hazard: facts stay unless retracted
                s.ks.fireAllRules();
                log("P5 (c) still in working memory after collection", String.valueOf(s.ks.getObjects(o -> o instanceof ActionCall).size()));
            }
        } else log("P5 (c) inserted facts", String.valueOf(b));
    }
}
