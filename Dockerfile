FROM eclipse-temurin:17-jre-jammy
WORKDIR /opt/cloudphoto
COPY service/build/install/service/ ./
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=55 -XX:ActiveProcessorCount=2 -XX:+UseSerialGC -Djava.io.tmpdir=/tmp"
USER 65532:65532
ENTRYPOINT ["/opt/cloudphoto/bin/service"]
