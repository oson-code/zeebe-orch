package uz.osoncode.zeebeorch.e2e.conformance;

import java.util.Map;

/** A worker written with the client that is tested. See docs/conformance.md for what it has to do. */
interface WorkerProgram {

    void start(Map<String, String> environment);

    /** Asks it to stop, as Docker and Kubernetes do, and waits until it has. */
    void stop();

    /** Ends it at once, as a crash would. Does nothing when it isn't running. */
    void kill();

    /** @return what it has written so far. */
    String output();
}
