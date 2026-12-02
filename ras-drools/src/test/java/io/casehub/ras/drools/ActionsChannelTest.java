package io.casehub.ras.drools;

import io.casehub.ras.api.DetectionSignal;
import io.casehub.ras.api.SituationContext;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ActionsChannelTest {

    @Test
    void actions_channel_preserves_order() {
        var drl = """
                package io.casehub.test;
                import io.cloudevents.CloudEvent;
                rule "action-order-test"
                when
                    $e : CloudEvent()
                then
                    channels["actions"].send("action-1");
                    channels["actions"].send("action-2");
                    channels["actions"].send("action-3");
                    channels["results"].send(new io.casehub.ras.api.DetectionResult(
                        "test-ganglion", 0.9, io.casehub.ras.api.DetectionSignal.DETECTED,
                        java.util.Map.of()));
                end
                """;

        var config = new DroolsGanglionConfig(
                "test-ganglion",
                Set.of("test.event"),
                SessionMode.EPHEMERAL,
                ClockMode.REALTIME,
                List.of(),
                List.of(drl));

        var ganglion = new DroolsGanglion(config,
                new InMemoryDroolsSessionStore(), List.of());

        var event = CloudEventBuilder.v1()
                .withId("1")
                .withType("test.event")
                .withSource(URI.create("test"))
                .withTime(OffsetDateTime.now())
                .build();

        var context = SituationContext.initial("sit-1", "key-1", "tenant-1", Instant.now());
        var result = ganglion.detect(event, context);

        assertNotNull(result);
        assertEquals(DetectionSignal.DETECTED, result.signal());
        assertTrue(result.evidence().containsKey("action/test-ganglion/0"));
        assertTrue(result.evidence().containsKey("action/test-ganglion/1"));
        assertTrue(result.evidence().containsKey("action/test-ganglion/2"));
        assertEquals("action-1", result.evidence().get("action/test-ganglion/0"));
        assertEquals("action-2", result.evidence().get("action/test-ganglion/1"));
        assertEquals("action-3", result.evidence().get("action/test-ganglion/2"));
    }

    @Test
    void no_actions_means_no_evidence_keys() {
        var drl = """
                package io.casehub.test;
                import io.cloudevents.CloudEvent;
                rule "no-actions-test"
                when
                    $e : CloudEvent()
                then
                    channels["results"].send(new io.casehub.ras.api.DetectionResult(
                        "test-ganglion", 0.5, io.casehub.ras.api.DetectionSignal.WEAK,
                        java.util.Map.of()));
                end
                """;

        var config = new DroolsGanglionConfig(
                "test-ganglion",
                Set.of("test.event"),
                SessionMode.EPHEMERAL,
                ClockMode.REALTIME,
                List.of(),
                List.of(drl));

        var ganglion = new DroolsGanglion(config,
                new InMemoryDroolsSessionStore(), List.of());

        var event = CloudEventBuilder.v1()
                .withId("1")
                .withType("test.event")
                .withSource(URI.create("test"))
                .withTime(OffsetDateTime.now())
                .build();

        var context = SituationContext.initial("sit-1", "key-1", "tenant-1", Instant.now());
        var result = ganglion.detect(event, context);

        assertNotNull(result);
        assertFalse(result.evidence().keySet().stream()
                .anyMatch(k -> k.startsWith("action/")));
    }
}
