package uz.osoncode.zeebeorch.sandbox;

import java.nio.file.Path;
import java.util.Map;

/**
 * Settings of the sandbox.
 *
 * @param socket       where the runtime connects.
 * @param folder       for the files of guest programs. Best kept in memory.
 * @param guestPath    the class path for workers.
 * @param compilerPath the class path for the compiler.
 * @param firstUser    the first of the Linux user ids for guest programs; 0 runs them all as the user of the sandbox itself.
 * @param users        how many there are, which is also how many programs can run at once.
 */
public record SandboxSettings(Path socket, Path folder, String guestPath, String compilerPath, int firstUser, int users) {

    static SandboxSettings of(Map<String, String> environment) {
        return new SandboxSettings(Path.of(environment.getOrDefault("SANDBOX_SOCKET", "/run/zeebe-orch/sandbox.sock")), Path.of(environment.getOrDefault("SANDBOX_FOLDER", "/work")),
                environment.getOrDefault("SANDBOX_GUEST_PATH", "/app/guest/*"), environment.getOrDefault("SANDBOX_COMPILER_PATH", "/app/compiler/*"),
                Integer.parseInt(environment.getOrDefault("SANDBOX_FIRST_USER", "20000")), Integer.parseInt(environment.getOrDefault("SANDBOX_USERS", "200")));
    }
}
