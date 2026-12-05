# syntax=docker/dockerfile:1
# --- збирання ---
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

# --- запуск ---
FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl fontconfig fonts-dejavu-core \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --home /app netpulse
WORKDIR /app
COPY --from=build /src/target/app.jar /app/app.jar
RUN mkdir -p /app/data /app/results && chown -R netpulse /app
USER netpulse
EXPOSE 8083
ENV JAVA_OPTS="-Xmx2g -Djava.awt.headless=true"
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s \
  CMD curl -fs http://localhost:8083/actuator/health || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar \"$@\"", "--"]
