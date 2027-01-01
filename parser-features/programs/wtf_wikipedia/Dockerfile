ARG PARSER
FROM ${PARSER}
COPY wtf_wikipedia/program.mjs /parser/
ENTRYPOINT ["node", "--stack-size=4000", "/parser/program.mjs"]
