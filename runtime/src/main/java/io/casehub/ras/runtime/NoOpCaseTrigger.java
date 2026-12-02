package io.casehub.ras.runtime;

import io.casehub.ras.api.CaseTrigger;
import io.casehub.ras.api.CaseTriggerConfig;
import io.casehub.ras.api.SituationContext;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.UUID;

/**
 * Fallback {@link CaseTrigger} used when no case engine bridge is on the classpath.
 *
 * <p>The engine-backed implementation lives in engine's {@code casehub-engine-ras-adapter}
 * module, which keeps casehub-ras free of an engine dependency. Without it, situations
 * that resolve to {@code create-case} are logged and no case is started.
 */
@DefaultBean
@ApplicationScoped
public class NoOpCaseTrigger implements CaseTrigger {

    private static final java.util.logging.Logger LOG =
            java.util.logging.Logger.getLogger(NoOpCaseTrigger.class.getName());

    @Override
    public UUID fire(CaseTriggerConfig triggerConfig, SituationContext context) {
        LOG.warning("No CaseTrigger bridge on the classpath (add casehub-engine-ras-adapter) — "
                    + "situation '" + context.situationId() + "' did not start case ("
                    + triggerConfig.caseNamespace() + ", " + triggerConfig.caseName() + ", "
                    + triggerConfig.caseVersion() + ")");
        return null;
    }
}
