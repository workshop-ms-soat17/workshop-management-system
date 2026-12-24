# Multi-stage build para reduzir tamanho da imagem final
# Stage 1: Build com Maven
FROM maven:3.9.6-eclipse-temurin-21 AS builder

WORKDIR /app

# Copiar apenas pom.xml primeiro (aproveita cache Docker)
COPY pom.xml mvnw ./
COPY .mvn ./.mvn

# Download das dependências (cacheable layer)
RUN chmod +x mvnw && ./mvnw dependency:go-offline

# Copiar código-fonte
COPY src ./src

# Build da aplicação
RUN ./mvnw clean package -DskipTests

# Fetch the pinned agent separately so runtime images need no downloader.
FROM eclipse-temurin:21-jre-jammy AS telemetry
RUN curl --fail --silent --show-error --location \
    https://repo.maven.apache.org/maven2/io/opentelemetry/javaagent/opentelemetry-javaagent/2.28.1/opentelemetry-javaagent-2.28.1.jar \
    --output /tmp/opentelemetry-javaagent.jar \
    && printf '%s  %s\n' 'faa89bdeebf9b1f52be4a4374689176717b02a59df2d8f8b6eb9aa39f9292589' \
    /tmp/opentelemetry-javaagent.jar | sha256sum --check

# ---

# Stage 2: Runtime com Java slim
FROM eclipse-temurin:21-jre-jammy

WORKDIR /app

# Informações da imagem
LABEL maintainer="Workshop Management System Team"
LABEL description="Workshop Management System - Service Order API"
LABEL version="1.0.0"

# Criar usuário non-root por segurança
RUN useradd -m -u 1000 appuser

# O JAR fica com dono root e somente leitura para o appuser: o processo não consegue alterar o próprio binário.
COPY --from=builder /app/target/*.jar app.jar
COPY --from=telemetry /tmp/opentelemetry-javaagent.jar /app/opentelemetry-javaagent.jar

# Heap proporcional ao limite de memória do container (docker/K8s), em vez de um -Xmx fixo.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0"

# UID numérico: o Kubernetes só consegue verificar runAsNonRoot com um UID, não com um nome de usuário.
USER 1000

# Porta padrão do Spring Boot
EXPOSE 8080

# Forma exec (sem shell): a JVM é o PID 1 e recebe o SIGTERM para o desligamento gracioso. A espera pelo banco fica
# com o orquestrador (depends_on no compose, readiness no Kubernetes).
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
