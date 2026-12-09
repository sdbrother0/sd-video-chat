# syntax=docker/dockerfile:1

# ---------- Сборка native-бинарника (Spring Boot 4.2 требует GraalVM 25+) ----------
FROM ghcr.io/graalvm/native-image-community:25 AS build
WORKDIR /src

# Отдельный слой для Gradle wrapper и зависимостей, чтобы не качать их при каждой правке кода
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon dependencies > /dev/null

COPY src src
RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon nativeCompile \
    && cp build/native/nativeCompile/sd-video-chat /sd-video-chat

# ---------- Минимальный образ только с бинарником ----------
FROM debian:trixie-slim
RUN useradd --system --uid 10001 app \
    && mkdir /data && chown app /data
COPY --from=build /sd-video-chat /app/sd-video-chat
USER app
WORKDIR /app
# Постоянные комнаты (rooms.json); в compose сюда монтируется том
ENV CHAT_DATA_DIR=/data
VOLUME /data
EXPOSE 8081
ENTRYPOINT ["/app/sd-video-chat"]
