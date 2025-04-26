# syntax=docker/dockerfile:1

# --- Build: compile and package with the Gradle wrapper ---------------------------------
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

# Wrapper and build scripts first, so dependency downloads are cached between code changes.
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
COPY engine/build.gradle engine/
COPY server/build.gradle server/
RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon :server:dependencies > /dev/null

COPY engine/src engine/src
COPY server/src server/src
RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon :server:bootJar -x test \
    && cp server/build/libs/server-*.jar app.jar \
    && java -Djarmode=tools -jar app.jar extract --layers --destination extracted

# --- Run: JRE only, non-root, layered so image pushes only ship what changed -----------
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 10001 cardarena
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
USER cardarena
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=6 \
  CMD curl -fsS http://localhost:8080/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
