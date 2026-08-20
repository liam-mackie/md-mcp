package com.moneydance.modules.features.mcpserver.write;

import com.moneydance.modules.features.mcpserver.json.JsonArrayBuilder;
import com.moneydance.modules.features.mcpserver.json.JsonObjectBuilder;

/**
 * A change that has been worked out but not yet made.
 *
 * Every write tool produces one of these first. A dry run renders it and stops;
 * a real call renders it again, checks it still describes the same change, and
 * only then applies it.
 */
public final class WritePlan {

    /** The change itself. Runs on the Swing thread, with the data file open. */
    public interface Apply {
        JsonObjectBuilder run() throws Exception;
    }

    private final String summary;
    private final JsonArrayBuilder changes;
    private final boolean requiresConfirmation;
    private final Apply apply;

    public WritePlan(String summary, JsonArrayBuilder changes, boolean requiresConfirmation, Apply apply) {
        this.summary = summary;
        this.changes = changes;
        this.requiresConfirmation = requiresConfirmation;
        this.apply = apply;
    }

    public boolean requiresConfirmation() {
        return requiresConfirmation;
    }

    public int changeCount() {
        return changes.size();
    }

    public String summary() {
        return summary;
    }

    /**
     * The change rendered as JSON. Two plans that would do the same thing render
     * identically, which is what makes a confirmation token meaningful.
     */
    public String describe() {
        return new JsonObjectBuilder()
            .put("summary", summary)
            .putArray("changes", changes)
            .build();
    }

    JsonObjectBuilder apply() throws Exception {
        return apply.run();
    }
}
