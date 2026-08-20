package com.moneydance.modules.features.mcpserver.write;

/**
 * A write that was refused before anything changed, with a message meant for
 * whoever asked for it.
 */
public class WriteException extends Exception {
    public WriteException(String message) {
        super(message);
    }
}
