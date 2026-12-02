FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY gradle gradle
COPY gradlew settings.gradle build.gradle ./
COPY src src
RUN chmod +x gradlew && ./gradlew installDist --no-daemon

FROM eclipse-temurin:21-jre
COPY --from=build /src/build/install/kotorossa-bot /opt/kotorossa-bot
WORKDIR /opt/kotorossa-bot
CMD ["/opt/kotorossa-bot/bin/kotorossa-bot"]
