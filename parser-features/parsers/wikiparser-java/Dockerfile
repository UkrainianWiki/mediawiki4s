FROM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS build
WORKDIR /build
COPY pom.xml dependencies.sha256 ./
RUN mvn --batch-mode --quiet \
      org.apache.maven.plugins:maven-dependency-plugin:3.11.0:copy-dependencies -DoutputDirectory=lib \
 && cd lib && sha256sum --check --strict --quiet ../dependencies.sha256 \
 && [ "$(ls | wc -l)" = "$(wc -l < ../dependencies.sha256)" ]
# The parser, with luaj and the Lua files of Scribunto that lie beside its source.
RUN git init --quiet parser && cd parser \
 && git fetch --quiet --depth 1 https://github.com/javalc6/wikiparser-java \
      feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c \
 && git checkout --quiet FETCH_HEAD \
 && cp lib/luaj-jse-3.0.2q.jar /build/lib/
# Its README says to set this constant for right results; as it comes it is set for speed.
RUN sed -i 's/strict_Lua_invocation = false;/strict_Lua_invocation = true;/' \
      parser/src/wiki/tools/WikiPage.java \
 && grep --quiet 'strict_Lua_invocation = true;' parser/src/wiki/tools/WikiPage.java
RUN mkdir classes \
 && find parser/src -name '*.java' > sources \
 && javac -nowarn --release 21 -encoding UTF-8 -cp 'lib/*' -d classes @sources \
 && cp -r parser/scripts/. parser/resources/. classes/
COPY Adapter.java ./
RUN javac --release 21 -encoding UTF-8 -cp 'classes:lib/*' -d classes Adapter.java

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
