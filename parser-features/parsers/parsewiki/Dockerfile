# The image has PHP and git; the parser needs nothing else.
FROM composer:2@sha256:e9b7acaf51666397cca0df2e570b7e1bf01a3bb8154737244025b6e215baaa0e
RUN git init --quiet /parser/source && cd /parser/source \
 && git fetch --quiet --depth 1 https://github.com/wiki-connect/ParseWiki \
      1c67b21483909a4fa254b761f4121e9335540734 \
 && git checkout --quiet FETCH_HEAD && rm -r .git
COPY parsewiki.php adapter.php /parser/
ENV HOME=/tmp
WORKDIR /tmp
ENTRYPOINT ["php", "/parser/adapter.php"]
