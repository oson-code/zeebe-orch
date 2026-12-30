package uz.osoncode.zeebeorch.orchestrator.support;

import org.springframework.test.util.TestSocketUtils;

/** Ports for programs that the tests start. */
public final class Ports {

    /** Linux takes the ports of outgoing connections from here on, so one of them could be gone when the program starts. */
    private static final int FIRST_OUTGOING_PORT = 32_768;

    private Ports() {
    }

    public static int free() {
        int port = TestSocketUtils.findAvailableTcpPort();
        while (port >= FIRST_OUTGOING_PORT) {
            port = TestSocketUtils.findAvailableTcpPort();
        }
        return port;
    }
}
