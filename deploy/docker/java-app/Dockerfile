# For the Spring Boot programs. Build the jar first; JAR is its path within the build context.
FROM eclipse-temurin:21-jre AS unpack
ARG JAR
WORKDIR /unpack
COPY ${JAR} app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination layers

FROM eclipse-temurin:21-jre
# the folder is for the socket of the Scala sandbox
RUN useradd --uid 10001 --user-group --create-home app && install -d -o 0 -g 10001 -m 0750 /run/zeebe-orch
WORKDIR /app
# from what changes least to what changes most
COPY --from=unpack /unpack/layers/dependencies/ ./
COPY --from=unpack /unpack/layers/spring-boot-loader/ ./
COPY --from=unpack /unpack/layers/snapshot-dependencies/ ./
COPY --from=unpack /unpack/layers/application/ ./
USER 10001
EXPOSE 8080 8081
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=3 CMD ["curl", "-fsS", "-o", "/dev/null", "http://localhost:8081/actuator/health/readiness"]
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=70", "-XX:+ExitOnOutOfMemoryError", "org.springframework.boot.loader.launch.JarLauncher"]
