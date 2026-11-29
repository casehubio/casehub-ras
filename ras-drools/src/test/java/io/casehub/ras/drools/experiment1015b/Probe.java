package io.casehub.ras.drools.experiment1015b;

import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import org.drools.model.codegen.ExecutableModelProject;
import org.kie.api.KieBase;
import org.kie.api.KieServices;
import org.kie.api.builder.KieBuilder;
import org.kie.api.builder.Message;
import org.kie.api.conf.EventProcessingOption;
import org.kie.api.runtime.KieSession;
import org.kie.api.runtime.conf.ClockTypeOption;
import org.kie.api.time.SessionPseudoClock;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** THROWAWAY experiment (issue 1015, round 2): raw KieBase built the same way the ganglion builds it. */
public final class Probe {
    private Probe() {}

    public static final Instant NOW = Instant.parse("2026-06-21T10:00:00Z");
    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final Map<String, Object> CACHE = new HashMap<>();

    public static final String IMPORTS = """
            import io.cloudevents.CloudEvent;
            import io.casehub.ras.api.DetectionResult;
            import io.casehub.ras.api.DetectionSignal;
            import java.util.Map;
            import java.util.List;
            import io.casehub.ras.drools.experiment1015.Customer;
            import io.casehub.ras.drools.experiment1015.Invoice;
            import io.casehub.ras.drools.experiment1015.Payment;
            import io.casehub.ras.drools.experiment1015b.Model.Product;
            import io.casehub.ras.drools.experiment1015b.Model.Order;
            import io.casehub.ras.drools.experiment1015b.Model.Tick;
            import io.casehub.ras.drools.experiment1015b.Model.Req;
            import io.casehub.ras.drools.experiment1015b.Model.App;
            import io.casehub.ras.drools.experiment1015b.Model.Ev;
            import io.casehub.ras.drools.experiment1015b.Model.ActionCall;
            """;

    /** Body = everything after package + imports (declares, globals, rules). */
    public static String drl(String body) {
        return "package exp1015b.p" + SEQ.incrementAndGet() + ";\n" + IMPORTS + "\n" + body;
    }

    public static String rule(String name, String when, String then) {
        return "rule \"" + name + "\"\nwhen\n" + when + "\nthen\n    " + then + "\nend\n";
    }

    public static KieBase build(String drl, boolean executableModel) {
        KieServices ks = KieServices.Factory.get();
        var kfs = ks.newKieFileSystem();
        var rid = ks.newReleaseId("io.casehub.ras.drools.exp1015b", "probe", String.valueOf(System.nanoTime()));
        kfs.generateAndWritePomXML(rid);
        kfs.write("src/main/resources/programmatic-0.drl", drl);
        KieBuilder kb = executableModel ? ks.newKieBuilder(kfs).buildAll(ExecutableModelProject.class)
                : ks.newKieBuilder(kfs).buildAll();
        var results = kb.getResults();
        if (results.hasMessages(Message.Level.ERROR)) {
            throw new IllegalStateException("DRL compilation failed: " + results.getMessages(Message.Level.ERROR));
        }
        var kbc = ks.newKieBaseConfiguration();
        kbc.setOption(EventProcessingOption.STREAM);
        return ks.newKieContainer(rid).newKieBase(kbc);
    }

    /** Cached; returns KieBase or a String describing the failure. */
    public static synchronized Object tryBuild(String body) {
        return CACHE.computeIfAbsent(body, b -> {
            try {
                return build(drl(b), true);
            } catch (Throwable t) {
                String m = String.valueOf(t).replace('\n', ' ');
                return "COMPILE-FAIL: " + m.substring(0, Math.min(700, m.length()));
            }
        });
    }

    public static String tryBuildMsg(String fullDrl, boolean exec) {
        try {
            build(fullDrl, exec);
            return "OK";
        } catch (Throwable t) {
            String m = String.valueOf(t).replace('\n', ' ');
            return "FAIL: " + m.substring(0, Math.min(500, m.length()));
        }
    }

    public static CloudEvent event() {
        return CloudEventBuilder.v1().withId("evt-1").withSource(URI.create("/test")).withType("billing.snapshot")
                .withTime(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC)).build();
    }

    public static Instant daysAgo(long d) { return NOW.minus(Duration.ofDays(d)); }

    /** Ephemeral style: clock at NOW, CloudEvent + all facts inserted, fire once. Returns count or failure text. */
    public static String count(String body, Object... facts) {
        Object r = fireOnce(body, facts);
        return r instanceof List<?> l ? String.valueOf(l.size()) : String.valueOf(r);
    }

    @SuppressWarnings("unchecked")
    public static Object fireOnce(String body, Object... facts) {
        Object b = tryBuild(body);
        if (!(b instanceof KieBase base)) return b;
        try (S s = new S(base, NOW)) {
            s.add(event());
            s.add(facts);
            s.fire();
            return new ArrayList<>(s.out);
        } catch (Throwable t) {
            return "RUNTIME-FAIL: " + t;
        }
    }

    public static final class S implements AutoCloseable {
        public final KieSession ks;
        public final List<Object> out = new ArrayList<>();
        public final SessionPseudoClock clock;

        public S(KieBase base, Instant start) {
            var ksc = KieServices.Factory.get().newKieSessionConfiguration();
            ksc.setOption(ClockTypeOption.PSEUDO);
            ks = base.newKieSession(ksc, null);
            ks.registerChannel("out", out::add);
            clock = ks.getSessionClock();
            clock.advanceTime(start.toEpochMilli(), TimeUnit.MILLISECONDS);
        }

        public S add(Object... facts) { for (Object f : facts) ks.insert(f); return this; }
        public S advance(Duration d) { clock.advanceTime(d.toMillis(), TimeUnit.MILLISECONDS); return this; }
        public long now() { return clock.getCurrentTime(); }
        public int fire() { int before = out.size(); ks.fireAllRules(); return out.size() - before; }
        @Override public void close() { ks.dispose(); }
    }

    public static synchronized void log(String id, String text) {
        String line = "EXP1015B | " + id + " | " + text;
        System.out.println(line);
        try {
            Path dir = Path.of("target", "experiment1015b");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("observations.txt"), line + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
