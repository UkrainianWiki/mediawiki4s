FROM ruby:3.4-slim-trixie@sha256:99bc83f8c9df265e93b92afda71c3a01af9e826b51208383c48619c1e57ef109
WORKDIR /parser
COPY Gemfile Gemfile.lock ./
RUN bundle config set frozen true && bundle install --quiet
COPY wiki.rb adapter.rb ./
ENV HOME=/tmp LANG=C.UTF-8
ENTRYPOINT ["bundle", "exec", "ruby", "/parser/adapter.rb"]
