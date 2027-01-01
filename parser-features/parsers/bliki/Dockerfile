FROM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS build
WORKDIR /build
COPY pom.xml dependencies.sha256 ./
RUN mvn --batch-mode --quiet \
      org.apache.maven.plugins:maven-dependency-plugin:3.11.0:copy-dependencies -DoutputDirectory=lib \
 && cd lib && sha256sum --check --strict --quiet ../dependencies.sha256 \
 && [ "$(ls | wc -l)" = "$(wc -l < ../dependencies.sha256)" ]
# The parser with the Lua files of Scribunto that it names as a submodule, each at its commit.
RUN git init --quiet bliki && cd bliki \
 && git fetch --quiet --depth 1 https://github.com/axkr/info.bliki.wikipedia_parser \
      05f830e4b157980b04141e83686ad27d1b3c4f55 \
 && git checkout --quiet FETCH_HEAD \
 && git init --quiet /build/scribunto && cd /build/scribunto \
 && git fetch --quiet --depth 1 https://github.com/wikimedia/mediawiki-extensions-Scribunto \
      0d6a8f69811bbf63c3b0ae514ea674157cd4d98c \
 && git checkout --quiet FETCH_HEAD
RUN mkdir classes \
 && find bliki/bliki-core/src/main/java -name '*.java' > sources \
 && javac -nowarn --release 21 -encoding UTF-8 -cp 'lib/*' -d classes @sources \
 && cp -r scribunto/includes/engines/LuaCommon/lualib/. bliki/bliki-core/src/main/resources/. classes/
COPY Adapter.java ./
RUN javac --release 21 -cp 'classes:lib/*' -d classes Adapter.java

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
