package uz.osoncode.zeebeorch.e2e.conformance;

import java.text.MessageFormat;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestWatcher;

/** Prints the result of each check when it is known, and what the worker program wrote when one fails. */
final class Report implements BeforeEachCallback, TestWatcher {

    private static final int LINES = 40;

    private final Supplier<String> output;
    private long startedAt;

    Report(Supplier<String> output) {
        this.output = output;
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        startedAt = System.nanoTime();
    }

    @Override
    public void testSuccessful(ExtensionContext context) {
        print("passed", context);
    }

    @Override
    public void testFailed(ExtensionContext context, Throwable cause) {
        print("FAILED", context);
        List<String> lines = output.get().lines().toList();
        System.out.println(MessageFormat.format("{0}\n--- the last lines of the worker program:\n{1}\n---", cause.getMessage(), String.join("\n", lines.subList(Math.max(0, lines.size() - LINES), lines.size()))));
    }

    private void print(String result, ExtensionContext context) {
        String seconds = String.valueOf((System.nanoTime() - startedAt) / 1_000_000_000);
        System.out.println(MessageFormat.format("conformance {0} {1} {2} ({3} s)", result, context.getRequiredTestClass().getSimpleName(), context.getRequiredTestMethod().getName(), seconds));
    }
}
