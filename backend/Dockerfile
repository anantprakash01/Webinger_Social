# Webinger Collab API (Spring Boot, Java 21). Build: docker build -t collab-api backend/
# Runs as a non-root user; uploaded files live in /data/uploads (mount a volume there).

# ---- Build ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY src/ src/
# Tests run before merging; the image build only packages. The Maven repository is a build cache, so later builds
# don't download the dependencies again.
RUN --mount=type=cache,target=/root/.m2 sed -i 's/\r$//' mvnw && chmod +x mvnw \
    && ./mvnw -B -ntp -DskipTests package && cp target/collab-*.jar /src/app.jar

# ---- Run ----
FROM eclipse-temurin:21-jre
RUN groupadd --system collab && useradd --system --gid collab --home /app collab \
    && mkdir -p /app /data/uploads && chown -R collab:collab /app /data
WORKDIR /app
COPY --from=build /src/app.jar app.jar
USER collab
ENV UPLOAD_DIR=/data/uploads \
    # Leave room for the OS on a small VM; the heap follows the container's memory limit.
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
