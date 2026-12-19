FROM node:20-slim AS nodebin

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /tmp/pom-cache
COPY pom.xml .
RUN mkdir -p src/test/java/com/velqon/cache && \
    printf 'package com.velqon.cache;\nimport org.junit.jupiter.api.Test;\nclass CacheTest { @Test void ok() {} }\n' > src/test/java/com/velqon/cache/CacheTest.java && \
    mvn dependency:go-offline org.jacoco:jacoco-maven-plugin:0.8.12:prepare-agent test org.jacoco:jacoco-maven-plugin:0.8.12:report -B
WORKDIR /src
COPY src/SandboxServer.java .
RUN javac -d /out SandboxServer.java

FROM maven:3.9-eclipse-temurin-21
COPY --from=nodebin /usr/local/bin/node /usr/local/bin/node
COPY --from=nodebin /usr/local/lib/node_modules /usr/local/lib/node_modules
RUN ln -s /usr/local/lib/node_modules/npm/bin/npm-cli.js /usr/local/bin/npm && \
    groupadd -r sandbox && useradd -r -g sandbox -m -d /home/sandbox sandbox && \
    mkdir -p /opt/react-cache && \
    npm install --prefix /opt/react-cache --no-save --no-audit --no-fund react@18.3.1 react-dom@18.3.1 vite@5.4.11 @vitejs/plugin-react@4.3.4 && \
    chown -R sandbox:sandbox /opt/react-cache
WORKDIR /app
COPY --from=build /out /app
COPY --from=build /root/.m2 /home/sandbox/.m2
RUN mkdir -p /var/velqon/workspaces && chown -R sandbox:sandbox /app /home/sandbox /var/velqon/workspaces
USER sandbox
EXPOSE 8090
ENTRYPOINT ["java", "-Xmx128m", "-cp", "/app", "SandboxServer"]
