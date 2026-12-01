# Gradle 로 실행용 jar 를 만들고(1단계) JRE 17 위에서 실행한다(2단계).
# 프로필과 DB 접속 정보는 실행할 때 환경 변수로 넣는다(compose.homeserver.yml 참고).

# ── 1단계: 빌드 ──────────────────────────────────────────────
FROM eclipse-temurin:17-jdk AS build
WORKDIR /workspace
# 소스에 한글 문자열이 있다. build.gradle 에 인코딩 지정이 없어 여기서 UTF-8 로 고정한다.
ENV JAVA_TOOL_OPTIONS="-Dfile.encoding=UTF-8"
COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
COPY src ./src
# Gradle 배포판과 의존성은 빌드 캐시에 남겨 다음 빌드에서 다시 받지 않는다.
# bootJar 만 실행하므로 테스트는 돌지 않는다.
RUN --mount=type=cache,id=sw-hackathon-backend-gradle,target=/root/.gradle \
    chmod +x gradlew && ./gradlew --no-daemon bootJar

# ── 2단계: 실행 ──────────────────────────────────────────────
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /workspace/build/libs/*.jar /app/app.jar
# root 가 아닌 계정으로 실행한다. 앱은 디스크에 쓰지 않는다(로그는 표준 출력).
USER 10001:10001
EXPOSE 5041
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
