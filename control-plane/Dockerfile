FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN sh ./mvnw -B -q -ntp dependency:go-offline
COPY src src
# Tests run in the pipeline, not in the image build.
RUN sh ./mvnw -B -q -ntp -DskipTests package

FROM eclipse-temurin:25-jre-alpine
# Install the security fixes published since the base image was built, then
# create the user. A numeric user id lets Kubernetes and Docker check that it
# is not root.
# hadolint ignore=DL3017,DL3018
RUN apk upgrade --no-cache \
    && addgroup -S -g 10001 app \
    && adduser -S -u 10001 -G app app
WORKDIR /app
COPY --from=build /app/target/control-plane-0.0.1-SNAPSHOT.jar app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
