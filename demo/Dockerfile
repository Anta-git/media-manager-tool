# The public demo: sample pictures only, and nothing can be changed.
#   mvn package && docker build -f demo/Dockerfile -t media-manager-demo . && docker run -p 8080:8080 media-manager-demo
FROM eclipse-temurin:21-jre
RUN useradd --create-home app && mkdir /app /data && chown app /data
COPY demo/pictures /demo/pictures
# Newest come first, so this puts the near-identical copies last
RUN find /demo/pictures/copies -type f -exec touch -d '1 day ago' {} +
COPY demo/credits.html /demo/
COPY demo/prepare.sh /app/
COPY target/media-manager-tool-*.jar /app/app.jar
# PostgreSQL refuses to run as root
USER app
ENV SERVER_ADDRESS=0.0.0.0 \
    PHOTOS_DATA_DIR=/data \
    PHOTOS_OPEN_BROWSER=false \
    PHOTOS_DEMO_PICTURES=/demo/pictures \
    JAVA_TOOL_OPTIONS="-Xmx256m -XX:+UseSerialGC -XX:TieredStopAtLevel=1"
RUN sh /app/prepare.sh
EXPOSE 8080
CMD ["java", "-jar", "/app/app.jar"]
