# API image. Build it from this folder:
#   docker build -t live-auctions-api apps/api
# The tests run in the CI job "API - build and tests (Maven)", so the image build skips them.

# Stage 1: build the Spring Boot jar with the Maven wrapper. Not Alpine: the compiler of the gRPC contract
# (GPW-157) needs glibc.
FROM eclipse-temurin:17-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY scripts/download-dependencies.sh scripts/
COPY src/main/proto src/main/proto
COPY src/main/resources/soap src/main/resources/soap
# A Windows checkout may turn the scripts into CRLF, which /bin/sh cannot run.
RUN sed -i 's/\r$//' mvnw scripts/download-dependencies.sh && chmod +x mvnw \
  && sh scripts/download-dependencies.sh
COPY src src
RUN ./mvnw -B -q package -DskipTests && cp target/*.jar app.jar

# Stage 2: run the jar on a JRE as a non-root user.
FROM eclipse-temurin:17-jre-alpine
RUN addgroup -S app && adduser -S -G app app
WORKDIR /app
COPY --from=build /app/app.jar app.jar
USER app
EXPOSE 8080
# Size the heap from the container memory limit, not from the host memory.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
