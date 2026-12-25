# syntax=docker/dockerfile:1

# Build from the repository root, so the sources are in the build context:
#
#   docker build -f src/docker/Dockerfile -t smart-wallet .
#
# Matches java.version in pom.xml. Bump both together.
ARG JAVA_VERSION=17

# ---------------------------------------------------------------- build
FROM eclipse-temurin:${JAVA_VERSION}-jdk AS build
WORKDIR /workspace

# Git on Windows checks the wrapper out with CRLF line endings, which Linux
# refuses to run, so they are normalised here.
COPY mvnw pom.xml ./
COPY .mvn/ .mvn/
RUN sed -i 's/\r$//' mvnw .mvn/wrapper/maven-wrapper.properties && chmod +x mvnw

# CI lints and tests every change already; the image only has to package it.
COPY src/main/ src/main/
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -q -DskipTests -Dcheckstyle.skip package \
    && cp target/smart-wallet-application-*.jar app.jar \
    && java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

# -------------------------------------------------------------- runtime
FROM eclipse-temurin:${JAVA_VERSION}-jre AS runtime
WORKDIR /app

RUN useradd --system --no-create-home --shell /usr/sbin/nologin wallet

# One image layer per jar layer, least changing first: a code change then
# rebuilds and ships only the last few hundred kilobytes.
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

USER wallet
EXPOSE 8080

# The prod profile reads DB_URL, DB_USERNAME and DB_PASSWORD.
ENV SPRING_PROFILES_ACTIVE=prod \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"

# The login page is public and needs no session. bash can open a TCP
# connection by itself, so the image does not need curl.
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=5 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /login HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && head -n 1 <&3 | grep -q ' 200'"]

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
