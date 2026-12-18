# MediaWiki 1.48 from pinned master commits (no REL1_48 existed when this was written), on the
# official 1.47 image for PHP, its extensions and /var/www/data. Build: scripts/version-scan.sh image
FROM mediawiki:1.47

ARG MEDIAWIKI_COMMIT
ARG VENDOR_COMMIT

LABEL org.mediawiki4s.core-commit=${MEDIAWIKI_COMMIT} \
      org.mediawiki4s.vendor-commit=${VENDOR_COMMIT}

# The base's bundled skins and extensions are kept (they are 1.47's); core and vendor are replaced.
RUN set -eu; \
    test -n "${MEDIAWIKI_COMMIT}" || { echo "MEDIAWIKI_COMMIT is required" >&2; exit 1; }; \
    test -n "${VENDOR_COMMIT}" || { echo "VENDOR_COMMIT is required" >&2; exit 1; }; \
    export GIT_CONFIG_GLOBAL=/keep.gitconfig; \
    git config --global --add safe.directory '*'; \
    mkdir /keep; \
    mv /var/www/html/skins /var/www/html/extensions /keep/; \
    find /var/www/html -mindepth 1 -maxdepth 1 -exec rm -rf {} +; \
    git init -q /var/www/html; \
    git -C /var/www/html fetch -q --depth 1 https://github.com/wikimedia/mediawiki "${MEDIAWIKI_COMMIT}"; \
    git -C /var/www/html checkout -q FETCH_HEAD; \
    rm -rf /var/www/html/skins /var/www/html/extensions /var/www/html/vendor; \
    mv /keep/skins /keep/extensions /var/www/html/; \
    git init -q /var/www/html/vendor; \
    git -C /var/www/html/vendor fetch -q --depth 1 https://github.com/wikimedia/mediawiki-vendor "${VENDOR_COMMIT}"; \
    git -C /var/www/html/vendor checkout -q FETCH_HEAD; \
    rm -rf /var/www/html/.git /var/www/html/vendor/.git /keep /keep.gitconfig; \
    mkdir -p /var/www/html/cache /var/www/html/images; \
    chown -R www-data:www-data /var/www/html/cache /var/www/html/images

ENV MEDIAWIKI_MAJOR_VERSION=1.48 \
    MEDIAWIKI_VERSION=1.48.0-alpha
