ARG PARSER
FROM ${PARSER}
COPY wikiapi/program.js /parser/program.js
ENTRYPOINT ["node", "--stack-size=4000", "/parser/program.js"]
