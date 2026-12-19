FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn dependency:go-offline -B
COPY src ./src
RUN mvn package -DskipTests -B

FROM maven:3.9-eclipse-temurin-21
RUN groupadd -r velqon && useradd -r -g velqon -m -d /home/velqon velqon
WORKDIR /app
COPY --from=build /root/.m2 /home/velqon/.m2
COPY --from=build /app/target/velqon-backend-0.1.0.jar app.jar
RUN mkdir -p /tmp/velqon-sandbox && chown -R velqon:velqon /app /home/velqon /tmp/velqon-sandbox
USER velqon
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
