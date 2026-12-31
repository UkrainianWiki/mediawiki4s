FROM rust:1.100-slim-trixie@sha256:ad7ede69a91f2774ba938f9beeb7971568f056854f269b7be7b27cfb4d72062e AS build
WORKDIR /program
COPY scatter-wikitext-expand/Cargo.toml scatter-wikitext-expand/Cargo.lock ./
COPY scatter-wikitext-expand/src ./src
RUN cargo build --release --locked --jobs 3

FROM debian:trixie-slim@sha256:faa19aad47c2bab02ff384beff2e98af8a452d6a089015a639b502e123d48979
COPY --from=build /program/target/release/program /program/program
ENTRYPOINT ["/program/program"]
