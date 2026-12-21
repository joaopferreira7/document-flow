# Estágio 1: build com JDK 21
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src src
# Os testes rodam na CI e no ./mvnw verify; aqui só o empacotamento.
RUN ./mvnw -B -q package -DskipTests \
 && java -Djarmode=tools -jar target/document-flow-*.jar extract --layers --launcher --destination extracted

# Estágio 2: execução com JRE 21, usuário sem privilégios, camadas separadas para cache
FROM eclipse-temurin:25-jre
# correções do sistema que saíram depois da imagem base; o pebble vem nela, não é usado e acumula falhas
RUN apt-get update -qq && apt-get upgrade -y -qq && rm -rf /var/lib/apt/lists/* /usr/bin/pebble \
 && useradd --system --uid 10001 --home-dir /app app \
 && mkdir -p /var/lib/documentflow/files && chown app /var/lib/documentflow/files
WORKDIR /app
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
USER app
EXPOSE 8080
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
