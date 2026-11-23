FROM maven:3.9.16-eclipse-temurin-17@sha256:1a352420f7aba21f5ad08df31bab55f74c013fb491f1ae8ab1dd7ff9ed698584 AS build
WORKDIR /build
COPY pom.xml ./
RUN mvn -B -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:17-jre-jammy@sha256:fd8fcfc0a08450cb9989b780d5c2d4e62d10d94bb7a0624e41d5431dc09fbaf9
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 neighbortrade \
    && useradd --uid 10001 --gid 10001 --no-create-home neighbortrade \
    && mkdir -p /app /var/lib/neighbortrade/images \
    && chown -R 10001:10001 /app /var/lib/neighbortrade
WORKDIR /app
COPY --from=build --chown=10001:10001 /build/target/neighbortrade-backend-0.1.0-SNAPSHOT.jar /app/app.jar
USER 10001:10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70.0 -Djava.awt.headless=true"
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/app.jar"]
