ARG PARSER
FROM ${PARSER} AS parser

FROM mcr.microsoft.com/dotnet/sdk:8.0.428-alpine3.24@sha256:4f4992f8f302150e4adb5e78c324731e968493a30c0638985ba29cb42a858cd6 AS build
ENV DOTNET_CLI_TELEMETRY_OPTOUT=1 DOTNET_NOLOGO=1
COPY --from=parser /parser /parser
COPY mwparserfromscratch/program.csproj mwparserfromscratch/Program.cs /program/
RUN dotnet publish /program/program.csproj --configuration Release -maxcpucount:3 --output /built

FROM parser
COPY --from=build /built /program
ENTRYPOINT ["dotnet", "/program/program.dll"]
