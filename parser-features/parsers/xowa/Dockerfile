FROM eclipse-temurin:8-jdk-noble@sha256:91e7c8037c34c18acf7767e27bb936c803be3f42920a3627bcfb3e4c2782a6dc AS build
WORKDIR /build
ADD --chmod=644 --checksum=sha256:b231c9e2aa01f8f7e861f2adefa08085e6114cdbce328eed45f79b3396115b77 \
  https://github.com/gnosygnu/xowa/releases/download/v4.6.15.2101/xowa_app_linux_64_v4.6.15.2101.zip xowa.zip
ADD --chmod=644 --checksum=sha256:dd0ce1b55a3ed2080cb70f9c655850cda86c206862310009dcb5e5c95265a5e0 \
  https://repo1.maven.org/maven2/com/google/code/gson/gson/2.13.2/gson-2.13.2.jar gson.jar
RUN mkdir xowa classes && cd xowa && jar xf ../xowa.zip \
 && rm -r bin/linux_64/xulrunner bin/linux_64/python
# SQLite's library, which its driver would unpack into /tmp, where no program may run.
RUN mkdir native && cd native && jar xf ../xowa/bin/any/java/jdbc/sqlite/sqlite-jdbc-3.18.0.jar \
      org/sqlite/native/Linux/x86_64/libsqlitejdbc.so \
 && mv org/sqlite/native/Linux/x86_64/libsqlitejdbc.so . && rm -r org
COPY Adapter.java ./
RUN javac -encoding UTF-8 -cp 'xowa/xowa_linux_64.jar:gson.jar' -d classes Adapter.java

FROM eclipse-temurin:8-jre-noble@sha256:38b3e9d4502b41b7121d487d21d9ecaec97a785f3db956d5016234f621e9b72a
RUN apt-get update \
 && apt-get install --yes --no-install-recommends \
      faketime=0.9.10-2.1 libfaketime=0.9.10-2.1 \
 && rm -rf /var/lib/apt/lists/*
COPY --from=build /build/xowa /parser/xowa
# The Lua 5.1 that comes with it, under the name that it looks for once its installer has run.
RUN cd /parser/xowa/bin/linux_64/lua && cp lua_install lua && chmod 755 lua
COPY --from=build /build/gson.jar /parser/
COPY --from=build /build/native /parser/native
COPY --from=build /build/classes /parser/classes
ENV TZ=UTC LD_PRELOAD=/usr/lib/x86_64-linux-gnu/faketime/libfaketime.so.1 \
    FAKETIME="2026-01-02 03:04:05" FAKETIME_DONT_FAKE_MONOTONIC=1
WORKDIR /tmp
ENTRYPOINT ["java", "-Xmx1g", "-Xss16m", "-XX:-OmitStackTraceInFastThrow", "-Djava.awt.headless=true", "-Dorg.sqlite.lib.path=/parser/native", "-Dorg.sqlite.lib.name=libsqlitejdbc.so", "-Dfile.encoding=UTF-8", "-cp", "/parser/classes:/parser/gson.jar:/parser/xowa/xowa_linux_64.jar", "Adapter"]
