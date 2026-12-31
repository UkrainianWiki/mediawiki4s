FROM mediawiki:1.47.1@sha256:e2e3e9db737b3a24720bd381ebcca2952b211a1637f32a546e426ff4af40efae
COPY Protocol.php classic/Program.php /program/
# A wiki with a database that is made here; a run takes a copy of it, since it may write to /tmp only.
RUN mkdir /wiki \
 && php maintenance/run.php install --dbtype sqlite --dbpath /wiki --lang en \
      --pass "$(head -c 18 /dev/urandom | base64)" --server http://localhost Zz Admin > /dev/null \
 && printf '%s\n' "wfLoadExtension( 'Cite' );" "\$wgSQLiteDataDir = '/tmp/wiki';" \
      "\$wgCacheDirectory = '/tmp';" "\$wgMainCacheType = CACHE_NONE;" >> LocalSettings.php \
 && chmod -R a+rX /wiki LocalSettings.php
ENTRYPOINT ["sh", "-c", "cp -r /wiki /tmp/wiki && exec php maintenance/run.php /program/Program.php"]
