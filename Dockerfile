# Stage 1: Compile pure-Java backend using JDK 17
FROM eclipse-temurin:17-jdk-alpine AS build
WORKDIR /app
COPY backend/src ./backend/src
RUN javac -d backend/out backend/src/sudoku/*.java

# Stage 2: Minimal JRE 17 runtime serving both API & static frontend
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /app/backend/out ./backend/out
COPY frontend ./frontend

ENV PORT=8080
EXPOSE 8080

CMD ["java", "-cp", "backend/out", "sudoku.Main"]
