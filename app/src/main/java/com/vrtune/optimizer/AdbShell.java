package com.vrtune.optimizer;

import java.io.IOException;

/** A connected ADB session that can run shell commands (legacy TCP or Wireless-debugging TLS). */
interface AdbShell {
    /** Receives one output line at a time; return false to stop reading. */
    interface LineListener {
        boolean onLine(String line);
    }

    String shell(String command) throws IOException;

    /** Runs a long-lived command and hands each output line to the listener until it ends or the listener stops. */
    void stream(String command, LineListener listener) throws IOException;

    boolean isOpen();

    int maxCommandLength();

    void close();
}
