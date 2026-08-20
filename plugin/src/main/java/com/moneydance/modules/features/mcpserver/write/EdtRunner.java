package com.moneydance.modules.features.mcpserver.write;

import com.moneydance.modules.features.mcpserver.McpLogger;

import javax.swing.SwingUtilities;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs a change on Moneydance's own UI thread.
 *
 * The MCP server answers requests on a socket thread pool. Moneydance's data
 * model and the register that displays it both expect to be touched from the
 * Swing event thread, so every mutation is handed over to it and waited on.
 */
public final class EdtRunner {

    private EdtRunner() {
    }

    public static <T> T runAndWait(Callable<T> work) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            return work.call();
        }

        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Exception> failure = new AtomicReference<>();

        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    result.set(work.call());
                } catch (Exception e) {
                    failure.set(e);
                }
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw e;
        } catch (InvocationTargetException e) {
            throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
        } catch (Error e) {
            // No event thread available (headless tooling, for instance): the
            // change still has to happen, so it runs here instead.
            McpLogger.log("No event thread available, applying change on the calling thread");
            return work.call();
        }

        if (failure.get() != null) throw failure.get();
        return result.get();
    }
}
