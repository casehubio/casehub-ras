package io.casehub.ras.drools.experiment1015;

import io.casehub.ras.api.DetectionResult;
import io.casehub.ras.api.DetectionSignal;
import io.casehub.ras.api.SituationContext;
import io.casehub.ras.drools.ClockMode;
import io.casehub.ras.drools.DroolsGanglion;
import io.casehub.ras.drools.DroolsGanglionConfig;
import io.casehub.ras.drools.DroolsObjectExtractor;
import io.casehub.ras.drools.InMemoryDroolsSessionStore;
import io.casehub.ras.drools.ResultCollectionStrategy;
import io.casehub.ras.drools.SessionMode;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import org.drools.model.codegen.ExecutableModelProject;
import org.junit.jupiter.api.Test;
import org.kie.api.KieBase;
import org.kie.api.KieServices;
import org.kie.api.builder.Message;
import org.kie.api.conf.EventProcessingOption;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.conf.ClockTypeOption;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** THROWAWAY experiment (issue 1015): outline -> tree -> DRL -> real DroolsGanglion. */
class Experiment1015Test {

    static final Instant NOW = Instant.parse("2026-06-21T10:00:00Z");
    static final String GID = "exp1015";
    static final String EVENT_TYPE = "billing.snapshot";

    static final String EXAMPLE = """
            When all of the following hold:
            - a customer has an overdue invoice
            - any of:
              - the invoice total is over $10,000
              - the customer has had no payment in 90 days
            then:
            - escalate the customer to collections
            """;

    static final String NONE_OF = """
            When all of the following hold:
            - a customer has a pending invoice
            - none of:
              - the customer has had a payment in 30 days
              - the invoice total is under $100
            then:
            - flag the customer for review
            """;

    static final String ANY_NEW_FACTS = """
            When all of the following hold:
            - a customer has an overdue invoice
            - any of:
              - the customer has a payment under $50
              - the customer has a pending invoice over $1,000
            then:
            - flag the customer for review
            """;

    static final String TWO_ACTIONS = """
            When all of the following hold:
            - a customer has an overdue invoice
            - the invoice total is at least $10,000
            then:
            - escalate the customer to collections
            - notify the customer about the invoice
            """;

    static final DrlPrinter PRINTER = new DrlPrinter("io.casehub.ras.drools.experiment1015.generated", GID, Map.of(
            "Customer", Customer.class.getName(),
            "Invoice", Invoice.class.getName(),
            "Payment", Payment.class.getName()));

    static final Map<String, Harness> HARNESSES = new HashMap<>();

    /** One real DroolsGanglion per outline, facts supplied through a real DroolsObjectExtractor. */
    static final class Harness {
        final String drl;
        final DroolsGanglion ganglion;
        volatile List<Object> facts = List.of();

        Harness(String name, String outline) {
            Tree.Rule tree = OutlineParser.parse(name, outline);
            this.drl = PRINTER.rule(tree);
            dumpToFile(name, outline, tree, drl);
            var config = new DroolsGanglionConfig(GID, Set.of(EVENT_TYPE),
                    SessionMode.EPHEMERAL, ClockMode.PSEUDO, List.of(), List.of(drl),
                    ResultCollectionStrategy.ACCUMULATE);
            DroolsObjectExtractor extractor = new DroolsObjectExtractor() {
                @Override public Set<String> handledEventTypes() { return Set.of(EVENT_TYPE); }
                @Override public List<Object> extract(CloudEvent event) { return facts; }
            };
            this.ganglion = new DroolsGanglion(config, new InMemoryDroolsSessionStore(), List.of(extractor));
        }

        DetectionResult detect(Object... f) {
            this.facts = List.of(f);
            return ganglion.detect(event(), SituationContext.initial("sit-1", "key-1", "tenant-a", NOW));
        }
    }

    static synchronized Harness harness(String name, String outline) {
        return HARNESSES.computeIfAbsent(name, n -> new Harness(n, outline));
    }

    static CloudEvent event() {
        return CloudEventBuilder.v1().withId("evt-1").withSource(URI.create("/test")).withType(EVENT_TYPE)
                .withTime(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC)).build();
    }

    static void dumpToFile(String name, String outline, Tree.Rule tree, String drl) {
        String text = "=== OUTLINE (" + name + ") ===\n" + outline + "\n=== TREE ===\n" + Tree.dump(tree)
                + "\n=== DRL ===\n" + drl;
        System.out.println(text);
        try {
            Path dir = Path.of("target", "experiment1015");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(name + ".txt"), text);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static Instant daysAgo(long d) { return NOW.minus(Duration.ofDays(d)); }

    static boolean fired(DetectionResult r) { return r.signal() == DetectionSignal.DETECTED; }

    // ---- (a)(b)(c) the example ---------------------------------------------

    Harness example() { return harness("example", EXAMPLE); }

    @Test
    void example_treeShape() {
        Tree.Rule r = OutlineParser.parse("example", EXAMPLE);
        assertThat(r.when().items()).hasSize(3);
        assertThat(r.when().items().get(2)).isInstanceOf(Tree.Any.class);
        assertThat(r.then()).hasSize(1);
    }

    @Test
    void example_fires_overdue15000() {
        var c = new Customer("c1");
        var r = example().detect(c, new Invoice("i1", c, "15000", Invoice.Status.OVERDUE),
                new Payment("p1", c, "10", daysAgo(10)));
        assertThat(fired(r)).isTrue();
        assertThat(r.evidence()).containsEntry("action:escalate:c1:collections", List.of("c1", "collections"));
    }

    @Test
    void example_fires_overdue500_noPaymentAtAll() {
        var c = new Customer("c1");
        var r = example().detect(c, new Invoice("i1", c, "500", Invoice.Status.OVERDUE));
        assertThat(fired(r)).isTrue();
    }

    @Test
    void example_fires_overdue500_onlyPaymentIs100DaysOld() {
        var c = new Customer("c1");
        var r = example().detect(c, new Invoice("i1", c, "500", Invoice.Status.OVERDUE),
                new Payment("p1", c, "10", daysAgo(100)));
        assertThat(fired(r)).isTrue();
    }

    @Test
    void example_doesNotFire_overdue500_payment10DaysAgo() {
        var c = new Customer("c1");
        var r = example().detect(c, new Invoice("i1", c, "500", Invoice.Status.OVERDUE),
                new Payment("p1", c, "10", daysAgo(10)));
        assertThat(fired(r)).isFalse();
    }

    @Test
    void example_doesNotFire_noOverdueInvoice() {
        var c = new Customer("c1");
        var r = example().detect(c, new Invoice("i1", c, "15000", Invoice.Status.PENDING));
        assertThat(fired(r)).isFalse();
    }

    @Test
    void example_boundary_total10000_doesNotFireOnFirstBranch() {
        var c = new Customer("c1");
        // recent payment disables branch 2, so only branch 1 could fire
        var r = example().detect(c, new Invoice("i1", c, "10000", Invoice.Status.OVERDUE),
                new Payment("p1", c, "10", daysAgo(10)));
        assertThat(fired(r)).isFalse();
        var r2 = example().detect(c, new Invoice("i1", c, "10000.01", Invoice.Status.OVERDUE),
                new Payment("p1", c, "10", daysAgo(10)));
        assertThat(fired(r2)).isTrue();
    }

    @Test
    void example_boundary_total10000_withScaleDifference() {
        // BigDecimal("10000.00") vs literal 10000B: equals() differs, compareTo() does not
        var c = new Customer("c1");
        var r = example().detect(c, new Invoice("i1", c, "10000.00", Invoice.Status.OVERDUE),
                new Payment("p1", c, "10", daysAgo(10)));
        assertThat(fired(r)).isFalse();
    }

    @Test
    void example_otherCustomersRecentPaymentDoesNotBlock() {
        var c1 = new Customer("c1");
        var c2 = new Customer("c2");
        var r = example().detect(c1, c2, new Invoice("i1", c1, "500", Invoice.Status.OVERDUE),
                new Payment("p1", c2, "10", daysAgo(10)));
        assertThat(fired(r)).isTrue();
        assertThat(r.evidence()).containsOnlyKeys("action:escalate:c1:collections");
    }

    @Test
    void example_twoCustomersBothMatch_accumulateKeepsBoth() {
        var c1 = new Customer("c1");
        var c2 = new Customer("c2");
        var r = example().detect(c1, c2, new Invoice("i1", c1, "20000", Invoice.Status.OVERDUE),
                new Invoice("i2", c2, "20000", Invoice.Status.OVERDUE),
                new Payment("p1", c1, "10", daysAgo(1)), new Payment("p2", c2, "10", daysAgo(1)));
        assertThat(r.evidence()).containsOnlyKeys("action:escalate:c1:collections", "action:escalate:c2:collections");
    }

    /** How many times does the consequence run when BOTH or-branches are true? Needs raw session access. */
    @Test
    void example_bothBranchesTrue_rawFiringCount() {
        var c = new Customer("c1");
        var raw = rawFire(example().drl, c, new Invoice("i1", c, "15000", Invoice.Status.OVERDUE));
        System.out.println("EXP1015 both-branches-true: fireAllRules=" + raw.fired + " channelSends=" + raw.sent.size());
        assertThat(raw.fired).isEqualTo(OBSERVED_BOTH_BRANCH_FIRINGS);
        // through the ganglion the duplicate is invisible (ACCUMULATE merges identical evidence keys)
        var r = example().detect(c, new Invoice("i1", c, "15000", Invoice.Status.OVERDUE));
        assertThat(r.evidence()).hasSize(1);
    }

    static final int OBSERVED_BOTH_BRANCH_FIRINGS = 2;

    // ---- stress outlines ----------------------------------------------------

    @Test
    void noneOf() {
        var h = harness("none-of", NONE_OF);
        var c = new Customer("c1");
        assertThat(fired(h.detect(c, new Invoice("i1", c, "500", Invoice.Status.PENDING)))).isTrue();
        assertThat(fired(h.detect(c, new Invoice("i1", c, "500", Invoice.Status.PENDING),
                new Payment("p1", c, "10", daysAgo(5))))).isFalse();
        assertThat(fired(h.detect(c, new Invoice("i1", c, "500", Invoice.Status.PENDING),
                new Payment("p1", c, "10", daysAgo(45))))).isTrue();
        assertThat(fired(h.detect(c, new Invoice("i1", c, "50", Invoice.Status.PENDING)))).isFalse();
    }

    @Test
    void anyOf_branchesIntroduceDifferentFacts() {
        var h = harness("any-new-facts", ANY_NEW_FACTS);
        var c = new Customer("c1");
        var overdue = new Invoice("i1", c, "500", Invoice.Status.OVERDUE);
        assertThat(fired(h.detect(c, overdue))).isFalse();
        assertThat(fired(h.detect(c, overdue, new Payment("p1", c, "20", daysAgo(1))))).isTrue();
        assertThat(fired(h.detect(c, overdue, new Payment("p1", c, "200", daysAgo(1))))).isFalse();
        assertThat(fired(h.detect(c, overdue, new Invoice("i2", c, "2000", Invoice.Status.PENDING)))).isTrue();
        assertThat(fired(h.detect(c, overdue, new Invoice("i2", c, "900", Invoice.Status.PENDING)))).isFalse();
    }

    @Test
    void twoActions() {
        var h = harness("two-actions", TWO_ACTIONS);
        var c = new Customer("c1");
        var r = h.detect(c, new Invoice("i1", c, "10000", Invoice.Status.OVERDUE));
        assertThat(r.evidence()).containsOnlyKeys("action:escalate:c1:collections", "action:notify:c1:i1");
        assertThat(fired(h.detect(c, new Invoice("i1", c, "9999.99", Invoice.Status.OVERDUE)))).isFalse();
    }

    // ---- rejections -----------------------------------------------------------

    @Test
    void rejects_unresolvedDefinite() {
        assertThatThrownBy(() -> OutlineParser.parse("x", """
                When all of the following hold:
                - a customer has an overdue invoice
                - the payment amount is over $5
                then:
                - flag the customer for review
                """)).isInstanceOf(OutlineParser.Rejection.class)
                .hasMessageContaining("line 3").hasMessageContaining("unresolved reference 'the payment'");
    }

    @Test
    void rejects_ambiguousDefinite() {
        assertThatThrownBy(() -> OutlineParser.parse("x", """
                When all of the following hold:
                - a customer has an overdue invoice
                - the customer has a pending invoice
                - the invoice total is over $5
                then:
                - flag the customer for review
                """)).isInstanceOf(OutlineParser.Rejection.class)
                .hasMessageContaining("line 4").hasMessageContaining("ambiguous reference 'the invoice'")
                .hasMessageContaining("[2, 3]");
    }

    @Test
    void rejects_actionUsingBindingFromOrBranch() {
        assertThatThrownBy(() -> OutlineParser.parse("x", """
                When all of the following hold:
                - a customer has an overdue invoice
                - any of:
                  - the customer has a payment under $50
                  - the invoice total is over $10,000
                then:
                - notify the customer about the payment
                """)).isInstanceOf(OutlineParser.Rejection.class)
                .hasMessageContaining("line 7").hasMessageContaining("introduced on line 4");
    }

    @Test
    void rejects_structuralErrors() {
        assertThatThrownBy(() -> OutlineParser.parse("x", """
                When all of the following hold:
                - a customer has an overdue invoice
                - any of:
                then:
                - flag the customer for review
                """)).hasMessageContaining("line 3").hasMessageContaining("has no items");
        assertThatThrownBy(() -> OutlineParser.parse("x", """
                When all of the following hold:
                - a customer has an overdue invoice
                    - the invoice total is over $5
                then:
                - flag the customer for review
                """)).hasMessageContaining("line 3").hasMessageContaining("unexpected indentation");
        assertThatThrownBy(() -> OutlineParser.parse("x", """
                When all of the following hold:
                - a customer has an overdue invoice
                - the invoice looks suspicious
                then:
                - flag the customer for review
                """)).hasMessageContaining("line 3").hasMessageContaining("unrecognised clause");
        assertThatThrownBy(() -> OutlineParser.parse("x", """
                When all of the following hold:
                - a customer has an overdue invoice
                """)).hasMessageContaining("missing 'then:'");
    }

    // ---- side probe: CEP sliding-window form of "no payment in 90 days" -------

    /** Hand-written DRL (not printer output): Payment as @role(event) with explicit past timestamp. */
    @Test
    void probe_cepWindowVariant() {
        String drl = """
                package io.casehub.ras.drools.experiment1015.cep;
                import io.casehub.ras.api.DetectionResult;
                import io.casehub.ras.api.DetectionSignal;
                import java.util.Map;
                import io.casehub.ras.drools.experiment1015.Customer;
                import io.casehub.ras.drools.experiment1015.Invoice;
                import io.casehub.ras.drools.experiment1015.Payment;
                declare Payment @role(event) @timestamp(dateMillis) end
                rule "cep"
                when
                    $customer : Customer()
                    $invoice : Invoice( customer == $customer, status == Invoice.Status.OVERDUE )
                    not ( Payment( customer == $customer ) over window:time(90d) )
                then
                    channels["results"].send(new DetectionResult("exp1015", 1.0, DetectionSignal.DETECTED, Map.of()));
                end
                """;
        String outcome;
        try {
            var config = new DroolsGanglionConfig(GID, Set.of(EVENT_TYPE), SessionMode.EPHEMERAL, ClockMode.PSEUDO,
                    List.of(), List.of(drl), ResultCollectionStrategy.ACCUMULATE);
            List<Object>[] facts = new List[] { List.of() };
            DroolsObjectExtractor ex = new DroolsObjectExtractor() {
                @Override public Set<String> handledEventTypes() { return Set.of(EVENT_TYPE); }
                @Override public List<Object> extract(CloudEvent event) { return facts[0]; }
            };
            var g = new DroolsGanglion(config, new InMemoryDroolsSessionStore(), List.of(ex));
            var ctx = SituationContext.initial("sit-1", "key-1", "tenant-a", NOW);
            var c = new Customer("c1");
            var inv = new Invoice("i1", c, "500", Invoice.Status.OVERDUE);
            facts[0] = List.of(c, inv);
            boolean none = fired(g.detect(event(), ctx));
            facts[0] = List.of(c, inv, new Payment("p1", c, "10", daysAgo(10)));
            boolean recent = fired(g.detect(event(), ctx));
            facts[0] = List.of(c, inv, new Payment("p1", c, "10", daysAgo(100)));
            boolean old = fired(g.detect(event(), ctx));
            outcome = "compiled; fired with noPayment=" + none + " payment10d=" + recent + " payment100d=" + old
                    + " (wanted true/false/true)";
        } catch (RuntimeException e) {
            outcome = "FAILED: " + e;
        }
        System.out.println("EXP1015 CEP window probe: " + outcome);
    }

    // ---- raw KieBase, built the same way DroolsGanglion.buildKieBase does -----

    record Raw(int fired, List<Object> sent) {}

    static Raw rawFire(String drl, Object... facts) {
        KieServices ks = KieServices.Factory.get();
        var kfs = ks.newKieFileSystem();
        var rid = ks.newReleaseId("io.casehub.ras.drools", "exp1015-raw", String.valueOf(System.nanoTime()));
        kfs.generateAndWritePomXML(rid);
        kfs.write("src/main/resources/programmatic-0.drl", drl);
        var kb = ks.newKieBuilder(kfs).buildAll(ExecutableModelProject.class);
        assertThat(kb.getResults().getMessages(Message.Level.ERROR)).isEmpty();
        var kbc = ks.newKieBaseConfiguration();
        kbc.setOption(EventProcessingOption.STREAM);
        KieBase base = ks.newKieContainer(rid).newKieBase(kbc);
        var ksc = ks.newKieSessionConfiguration();
        ksc.setOption(ClockTypeOption.PSEUDO);
        KieSession session = base.newKieSession(ksc, null);
        List<Object> sent = new ArrayList<>();
        session.registerChannel("results", sent::add);
        session.insert(event());
        for (Object f : facts) session.insert(f);
        int fired = session.fireAllRules();
        session.dispose();
        return new Raw(fired, sent);
    }
}
