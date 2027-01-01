package ua.org.wikimedia.mediawiki4s.cli.mwx

/** The tool's version, as `mwx --version` prints it. */
private[mediawiki4s] object Version:

  /** The `Implementation-Version` of the manifest of the jar `mwx` runs from (sbt writes it into a
    * packaged jar); none when it runs from classes (the tests, `sbt run`).
    */
  def current: Option[String] =
    Option(getClass.getPackage).flatMap(p => Option(p.getImplementationVersion))

  /** `mwx {version}`, or `mwx (version unknown)` without one. */
  def line(version: Option[String]): String =
    version.fold(s"${CommandLine.Program} (version unknown)")(v => s"${CommandLine.Program} $v")
