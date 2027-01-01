ARG PARSER
FROM ${PARSER}
COPY react-wikitext/program.mjs /parser/
ENTRYPOINT ["node", "--stack-size=4000", "/parser/program.mjs"]
