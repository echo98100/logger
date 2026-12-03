# 1) 화면 빌드
FROM node:24-alpine AS frontend
WORKDIR /app/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

# 2) 서버 빌드 (화면은 1) 의 결과를 넣고 npm 빌드는 건너뜀)
FROM eclipse-temurin:21-jdk AS backend
WORKDIR /app
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN ./gradlew --no-daemon -q dependencies > /dev/null
COPY src src
COPY --from=frontend /app/frontend/dist frontend/dist
# 릴리스는 태그 버전(예: 0.1.1)을 넘긴다. 없으면 build.gradle 의 기본 버전
ARG VERSION=
RUN ./gradlew --no-daemon -q bootJar -PskipFrontend ${VERSION:+-PappVersion=$VERSION}

# 3) 실행
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 10001 logger
COPY --from=backend /app/build/libs/logger.jar app.jar
USER 10001
EXPOSE 8080
# 설정은 /app/config/application.yml 로 마운트하면 자동으로 읽힌다
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
