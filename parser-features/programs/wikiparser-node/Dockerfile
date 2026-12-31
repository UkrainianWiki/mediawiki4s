ARG PARSER
FROM ${PARSER}
COPY wikiparser-node/program.js /parser/program.js
ENTRYPOINT ["node", "--stack-size=4000", "/parser/program.js"]
