# Runs user code. Start it without a network, with a read-only file system, and with only these capabilities:
#   SETUID and SETGID to give each program a user of its own, CHOWN to show it its files, KILL to stop it.
# Build the modules first; the build context is worker-runtime-scala.
FROM eclipse-temurin:21-jre
# the runtime has the group 10001 and may use the socket; guest programs have not
RUN install -d -o 0 -g 10001 -m 0750 /run/zeebe-orch && install -d -m 0711 /work
WORKDIR /app
COPY guest/target/libraries/ guest/
COPY compiler/target/libraries/ compiler/
COPY sandbox/target/libraries/ sandbox/
COPY guest/target/worker-runtime-scala-guest-*.jar guest/guest.jar
COPY guest/target/worker-runtime-scala-guest-*.jar compiler/guest.jar
COPY compiler/target/worker-runtime-scala-compiler-*.jar compiler/compiler.jar
COPY sandbox/target/worker-runtime-scala-sandbox-*.jar sandbox/sandbox.jar
USER 0:10001
HEALTHCHECK --interval=10s --timeout=3s --start-period=20s --retries=3 CMD ["test", "-S", "/run/zeebe-orch/sandbox.sock"]
ENTRYPOINT ["java", "-Xmx256m", "-XX:+UseSerialGC", "-XX:+ExitOnOutOfMemoryError", "-XX:-UsePerfData", "-Dlogback.configurationFile=logback-sandbox.xml", "-cp", "/app/sandbox/*", "uz.osoncode.zeebeorch.sandbox.SandboxMain"]
