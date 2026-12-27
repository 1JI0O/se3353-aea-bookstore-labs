# ==============================================================================
# Stage 1 (Builder): Compile & package Spring Boot fat JAR with Maven + JDK 21
# ==============================================================================
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder

WORKDIR /build

# Copy pom.xml first to leverage Docker layer caching for Maven dependencies
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline

# Copy application source code and build executable Spring Boot JAR
COPY src ./src
RUN mvn -B clean package -DskipTests \
    && cp target/bookstore-backend-*.jar /build/app.jar

# ==============================================================================
# Stage 2 (Runtime): Minimal Alpine JRE 21 image without source code, Maven, JDK
# ==============================================================================
FROM eclipse-temurin:21-jre-alpine AS runtime

WORKDIR /app

# Create a dedicated non-root user for container runtime security
RUN addgroup -S appgroup && adduser -S appuser -G appgroup

# Copy ONLY the packaged JAR artifact from the builder stage
COPY --from=builder --chown=appuser:appgroup /build/app.jar /app/app.jar

USER appuser

EXPOSE 8080

ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -Djava.security.egd=file:/dev/./urandom"

# Active container healthcheck probing both MySQL and Redis connectivity via /api/health
HEALTHCHECK --interval=15s --timeout=5s --start-period=25s --retries=5 \
    CMD wget -qO- http://127.0.0.1:8080/api/health >/dev/null 2>&1 || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
