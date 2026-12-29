package uz.osoncode.zeebeorch.sandbox;

import java.io.File;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import uz.osoncode.zeebeorch.sandbox.enums.GuestKind;
import uz.osoncode.zeebeorch.sandbox.protocol.StartRequest;
import uz.osoncode.zeebeorch.sandbox.user.GuestUsers;

/** The command line of guest programs. */
@RequiredArgsConstructor
final class GuestCommand {

    private static final Map<GuestKind, String> PROGRAMS = Map.of(GuestKind.WORKER, "zeebeorch.internal.Main", GuestKind.COMPILER, "zeebeorch.compiler.Main");

    private final SandboxSettings settings;

    /** The program gets no environment, because that could tell it something. */
    ProcessBuilder of(StartRequest request, GuestUsers.GuestUser user, GuestFolder folder, List<Path> libraries) {
        List<String> command = new ArrayList<>(user.prefix());
        command.addAll(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), MessageFormat.format("-Xmx{0}m", String.valueOf(request.heapMb())),
                "-Xss1m", "-XX:MaxMetaspaceSize=256m", "-XX:ReservedCodeCacheSize=64m", "-XX:MaxDirectMemorySize=16m", "-XX:+UseSerialGC", "-XX:+ExitOnOutOfMemoryError", "-XX:-UsePerfData",
                "-XX:+DisableAttachMechanism", "-Xshare:auto", "-Dfile.encoding=UTF-8", "-Duser.home=/", "-cp", classPath(request.kind(), folder, libraries), PROGRAMS.get(request.kind())));
        ProcessBuilder builder = new ProcessBuilder(command).directory(folder.path().toFile());
        builder.environment().clear();
        builder.environment().putAll(Map.of("PATH", "/usr/bin:/bin", "LANG", "C.UTF-8"));
        return builder;
    }

    /** The first file with a class wins, so no library can replace a part of the sandbox. */
    private String classPath(GuestKind kind, GuestFolder folder, List<Path> libraries) {
        String own = kind == GuestKind.COMPILER ? settings.compilerPath() : String.join(File.pathSeparator, settings.guestPath(), folder.archive().toString());
        return Stream.concat(Stream.of(own), libraries.stream().map(Path::toString)).collect(Collectors.joining(File.pathSeparator));
    }
}
