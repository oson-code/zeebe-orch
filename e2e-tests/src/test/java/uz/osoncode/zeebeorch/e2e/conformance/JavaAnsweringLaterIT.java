package uz.osoncode.zeebeorch.e2e.conformance;

import java.util.Map;

/** The same rules hold when a handler returns before its job is done and another thread answers. */
class JavaAnsweringLaterIT extends ClientConformance {

    JavaAnsweringLaterIT() {
        super("redis", new JavaProgram(Map.of(JavaWorker.ANSWER_LATER, "true")));
    }
}
