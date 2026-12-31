# Releasing

A release runs from a tag `v{version}` through the workflow `Release`
(`.github/workflows/release.yml`) and the GitHub environment `release`. Nothing is published by a
build task and nothing is published without the owner's approval and a second, manual step in the
Central Portal. All artifacts share one version, taken from the tag (sbt-dynver).

## Once

Everything here is the owner's; no task, script or workflow does it.

1. The organisation `ua.org.wikimedia` (the group id), the GPL-3.0-or-later licence and the POM's
   `developers` entry are confirmed. If the namespace ever changes, change `organization` in
   `build.sbt` first (and the coordinates in `README.md`, `smoke/` and
   `docs/compatibility.md`).
2. Register and verify the namespace on the Central Portal (a DNS record on the organisation's
   domain), or name another namespace that is verified.
3. Create a signing key used for this project only, whose user id names the project and not a
   person, and publish its public part to a key server. Keep its secret part and passphrase out of
   the repository.
4. Create a Central Portal user token.
5. Create the GitHub environment `release` with a required reviewer, with a deployment tag rule `v*` (Deployment branches and tags), and add
   four secrets to the environment (not to the repository): `PGP_SECRET` (the armored secret key, base64-encoded as
   `sbt-ci-release` decodes it: `gpg --armor --export-secret-keys {key id} | base64 -w0`, or without
   `-w0` on macOS), `PGP_PASSPHRASE`, `SONATYPE_USERNAME` and `SONATYPE_PASSWORD` (the
   user token's two parts). Only the last step of the workflow reads them.
6. Add a tag ruleset that lets only maintainers create tags matching `v*`.
7. Add `smoke`, `compat` and `generated` to the required checks of the branch ruleset, beside
   `build` and `private-strings`.
8. With the first release, take "No version is published yet" out of `README.md`.

## Each release

1. See these checks green on the head of `main`: `build`, `generated`, `smoke`, `compat` and
   `private-strings`. CI builds `smoke/java` by Gradle only: run `mvn verify` there by hand
   ([CONTRIBUTING.md](../CONTRIBUTING.md#ci)).
2. Push the tag `v{major}.{minor}.{patch}` on a commit of `main` (`git tag v{version} {commit}`,
   `git push origin v{version}`). Only a tag of that form starts the workflow; the first step fails
   when the tagged commit is not on `main`.
3. Approve the job `release` in the run's page (the environment's reviewer). The job then checks
   formatting, runs the tests and `compatCheck`, regenerates the generated sources and the coverage
   report and fails if the tree changes, and runs `ci-release` with `CI_SONATYPE_RELEASE=sonaUpload`:
   it signs and uploads the artifacts as a deployment.
4. Inspect the deployment in the Central Portal (the thirty-one artifacts' coordinates and versions, the
   POM, the signatures and the sources and documentation jars), then publish it or drop it. Nothing
   is released until it is published there; a published version cannot be taken back.
5. Raise the compatibility baseline in a pull request on a branch such as `compat-baseline-{version}`:
   in `build.sbt`, in the definition of `CompatBaseline`, change `.orElse(None)` to
   `.orElse(Some("{version}"))` and keep the rest of the line, so the system property
   `mediawiki4s.compat.baseline` still overrides it (the baseline is `None` until the first release,
   and then nothing is promised about that release). Run `sbt compatCheck`: it now compares all
   thirty-one artifacts (the model, `apidocs`, `pageviews`, `cache`, the eight `wikitext` modules, `replicas`, the five `dumps` modules and the three `tables` modules included) with that version, with MiMa and TASTy-MiMa (the one in Java with MiMa alone)
   ([compatibility.md](compatibility.md)). Then open the pull request. Do this once `{version}` is
   on Maven Central.
6. Write the change notes. For a version that breaks compatibility they list every removed or
   retyped generated member (a snapshot refresh can remove an enumeration case or a setter), as
   `compatCheck` reports them.

A tag whose job failed before the upload is retried by fixing `main` and pushing a new patch tag;
a tag is not moved or re-pushed.
