FROM eclipse-temurin:21-jre
WORKDIR /app
COPY target/daily-board.jar /app/board.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/board.jar"]
