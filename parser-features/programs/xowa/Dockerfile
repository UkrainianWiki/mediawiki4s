ARG PARSER
FROM ${PARSER} AS parser

FROM eclipse-temurin:8-jdk-noble@sha256:91e7c8037c34c18acf7767e27bb936c803be3f42920a3627bcfb3e4c2782a6dc AS build
COPY --from=parser /parser /parser
COPY Protocol.java xowa/Program.java /program/
RUN mkdir /program/classes \
 && javac -nowarn -encoding UTF-8 -cp '/parser/gson.jar:/parser/xowa/xowa_linux_64.jar' \
      -d /program/classes /program/Protocol.java /program/Program.java

FROM ${PARSER}
COPY --from=build /program/classes /program/classes
ENTRYPOINT ["java", "-Xmx1g", "-Xss16m", "-XX:-OmitStackTraceInFastThrow", "-Djava.awt.headless=true", "-Dorg.sqlite.lib.path=/parser/native", "-Dorg.sqlite.lib.name=libsqlitejdbc.so", "-Dfile.encoding=UTF-8", "-cp", "/program/classes:/parser/gson.jar:/parser/xowa/xowa_linux_64.jar", "Program"]
