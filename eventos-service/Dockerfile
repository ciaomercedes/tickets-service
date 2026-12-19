# Etapa 1: compilar con Maven
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -q dependency:go-offline
COPY src ./src
RUN mvn -q clean package -DskipTests

# Etapa 2: imagen liviana solo con Java para ejecutar
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/target/eventos-service.jar app.jar
EXPOSE 8082
ENTRYPOINT ["java", "-Duser.timezone=America/Santiago", "-jar", "/app/app.jar"]