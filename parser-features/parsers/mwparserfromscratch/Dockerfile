FROM mcr.microsoft.com/dotnet/sdk:8.0.428-alpine3.24@sha256:4f4992f8f302150e4adb5e78c324731e968493a30c0638985ba29cb42a858cd6 AS build
ENV DOTNET_CLI_TELEMETRY_OPTOUT=1 DOTNET_NOLOGO=1
RUN apk add --no-cache git
RUN git init --quiet /source && cd /source \
    && git fetch --quiet --depth 1 https://github.com/CXuesong/MwParserFromScratch.git \
        43d4b979c0e3bbac2024dfd7fdd2767eac449164 \
    && git checkout --quiet FETCH_HEAD \
    && dotnet build MwParserFromScratch/MwParserFromScratch.csproj --configuration Release \
        -maxcpucount:3 -p:GeneratePackageOnBuild=false --output /built
COPY adapter.csproj Lines.cs Adapter.cs /adapter/
RUN dotnet publish /adapter/adapter.csproj --configuration Release -maxcpucount:3 --output /parser

FROM mcr.microsoft.com/dotnet/runtime:8.0.34-alpine3.24@sha256:a088dd404d4b1c7f7cad246d665eccfd5c05780a99a237a8643063d72dca2b0f
COPY --from=build /parser /parser
ENV HOME=/tmp DOTNET_EnableDiagnostics=0
WORKDIR /tmp
ENTRYPOINT ["dotnet", "/parser/adapter.dll"]
