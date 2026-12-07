# Bauen (witch-auth kommt aus GitHub Packages, dafür ein Token mit read:packages):
#
#   GITHUB_TOKEN=ghp_... docker build --secret id=github_token,env=GITHUB_TOKEN -t vfs .
#
# Der Token ist nur während "mvnw package" als Datei unter /run/secrets sichtbar
# und landet weder in einem Image-Layer noch in der Build-Historie.

FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY . .

# settings.xml enthält nur Platzhalter; Maven liest die Werte aus der Umgebung
ARG GITHUB_USER=FrankS68
RUN mkdir -p /root/.m2 && cat > /root/.m2/settings.xml <<'EOF'
<settings>
  <servers>
    <server>
      <id>github</id>
      <username>${env.GITHUB_USER}</username>
      <password>${env.GITHUB_TOKEN}</password>
    </server>
  </servers>
</settings>
EOF

RUN --mount=type=cache,target=/root/.m2/repository \
    --mount=type=secret,id=github_token,required=true \
    GITHUB_USER="$GITHUB_USER" GITHUB_TOKEN="$(cat /run/secrets/github_token)" \
    sh ./mvnw -B clean package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/vfs-*.jar app.jar

# /data:   H2-Datenbank (als Volume einbinden, sonst ist sie mit dem Container weg)
# /config: optional application.properties mit den OAuth-Secrets
VOLUME /data
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar", "--spring.profiles.active=docker"]
