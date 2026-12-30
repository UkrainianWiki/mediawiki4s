FROM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS build
WORKDIR /build
COPY pom.xml dependencies.sha256 ./
RUN mvn --batch-mode --quiet \
      org.apache.maven.plugins:maven-dependency-plugin:3.11.0:copy-dependencies -DoutputDirectory=lib \
 && cd lib && sha256sum --check --strict --quiet ../dependencies.sha256 \
 && [ "$(ls | wc -l)" = "$(wc -l < ../dependencies.sha256)" ]
COPY Adapter.java ./
RUN javac --release 21 -cp 'lib/*' -d classes Adapter.java

FROM eclipse-temurin:21-jre-noble@sha256:24993b031606539deb2743c4623a63285995177fcabbf8f99378a241dddab5f7
RUN apt-get update \
 && apt-get install --yes --no-install-recommends \
      faketime=0.9.10-2.1 libfaketime=0.9.10-2.1 \
 && rm -rf /var/lib/apt/lists/*
COPY --from=build /build/lib /parser/lib
COPY --from=build /build/classes /parser/classes
ENV TZ=UTC LD_PRELOAD=/usr/lib/x86_64-linux-gnu/faketime/libfaketime.so.1 \
    FAKETIME="2026-01-02 03:04:05" FAKETIME_DONT_FAKE_MONOTONIC=1
WORKDIR /tmp
ENTRYPOINT ["java", "-Xmx1g", "-Xss16m", "-XX:-OmitStackTraceInFastThrow", "-Dfile.encoding=UTF-8", "-cp", "/parser/classes:/parser/lib/*", "Adapter"]
