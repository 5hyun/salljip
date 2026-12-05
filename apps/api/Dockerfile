FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN ./gradlew dependencies --no-daemon
COPY src src
RUN ./gradlew bootJar --no-daemon
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
# OpenTelemetry Java agent: 켜려면 JAVA_TOOL_OPTIONS=-javaagent:/app/otel/opentelemetry-javaagent.jar 와 OTEL_* 환경변수를 준다.
ARG OTEL_AGENT_VERSION=2.11.0
RUN mkdir -p /app/otel && wget -q -O /app/otel/opentelemetry-javaagent.jar https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v${OTEL_AGENT_VERSION}/opentelemetry-javaagent.jar && chmod 644 /app/otel/opentelemetry-javaagent.jar
COPY --from=build /app/build/libs/*.jar app.jar
USER app
EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"
# 컨테이너 args(예: 일회성 수집 --housing-lab.ingest.region=...)도 앱에 넘긴다.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar \"$@\"", "--"]
