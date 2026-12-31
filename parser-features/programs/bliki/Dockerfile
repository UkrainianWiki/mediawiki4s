ARG PARSER
FROM ${PARSER} AS parser

FROM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS build
COPY --from=parser /parser /parser
COPY Protocol.java bliki/Program.java /program/
RUN javac -nowarn --release 21 -encoding UTF-8 -cp '/parser/classes:/parser/lib/*' -d /program/classes /program/*.java

FROM ${PARSER}
COPY --from=build /program/classes /program/classes
ENTRYPOINT ["java", "-Xmx1g", "-Xss16m", "-XX:-OmitStackTraceInFastThrow", "-Dfile.encoding=UTF-8", "-cp", "/program/classes:/parser/classes:/parser/lib/*", "Program"]
