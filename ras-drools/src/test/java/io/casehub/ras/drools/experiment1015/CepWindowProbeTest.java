package io.casehub.ras.drools.experiment1015;

import io.casehub.ras.api.SituationContext;
import io.casehub.ras.drools.ClockMode;
import io.casehub.ras.drools.DroolsGanglion;
import io.casehub.ras.drools.DroolsGanglionConfig;
import io.casehub.ras.drools.DroolsObjectExtractor;
import io.casehub.ras.drools.InMemoryDroolsSessionStore;
import io.casehub.ras.drools.ResultCollectionStrategy;
import io.casehub.ras.drools.SessionMode;
import io.cloudevents.CloudEvent;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static io.casehub.ras.drools.experiment1015.Experiment1015Test.*;

/**
 * THROWAWAY experiment (issue 1015) side probe: CEP sliding-window form of "no payment in N days"
 * (hand-written DRL, Payment as @role(event) with an explicit past @timestamp), through the real ganglion.
 * Prints outcomes only; asserts nothing.
 */
class CepWindowProbeTest {

    @Test
    void probe() {
        System.out.println("EXP1015 CEP probe window 90d (payments 10d/100d): " + cepProbe("90d", 10, 100));
        System.out.println("EXP1015 CEP probe window 2160h (payments 10d/100d): " + cepProbe("2160h", 10, 100));
        System.out.println("EXP1015 CEP probe window 20d (payments 10d/30d): " + cepProbe("20d", 10, 30));
    }

    @SuppressWarnings("unchecked")
    private static String cepProbe(String window, long recentDays, long oldDays) {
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
                    not ( Payment( customer == $customer ) over window:time(WINDOW) )
                then
                    channels["results"].send(new DetectionResult("exp1015", 1.0, DetectionSignal.DETECTED, Map.of()));
                end
                """.replace("WINDOW", window);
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
            facts[0] = List.of(c, inv, new Payment("p1", c, "10", daysAgo(recentDays)));
            boolean recent = fired(g.detect(event(), ctx));
            facts[0] = List.of(c, inv, new Payment("p1", c, "10", daysAgo(oldDays)));
            boolean old = fired(g.detect(event(), ctx));
            return "compiled; fired with noPayment=" + none + " recentPayment=" + recent + " oldPayment=" + old
                    + " (wanted true/false/true)";
        } catch (RuntimeException e) {
            String m = String.valueOf(e);
            return "FAILED: " + m.substring(0, Math.min(300, m.length()));
        }
    }
}
