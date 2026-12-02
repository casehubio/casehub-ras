package io.casehub.ras.drools;

import org.kie.api.runtime.Channel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ActionCollectingChannel implements Channel {

    private final List<Object> actions = new ArrayList<>();

    @Override
    public void send(Object object) {
        actions.add(object);
    }

    public List<Object> actions() {
        return Collections.unmodifiableList(actions);
    }
}
