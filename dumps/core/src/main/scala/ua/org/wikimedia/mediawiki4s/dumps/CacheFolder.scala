package ua.org.wikimedia.mediawiki4s.dumps

import java.nio.file.Path

/** Where the library's modules keep downloaded files when the caller names no folder. */
private[mediawiki4s] object CacheFolder:

  /** `$XDG_CACHE_HOME/mediawiki4s/{name}` of `env`, or `~/.cache/mediawiki4s/{name}` when the
    * variable is not set or empty.
    */
  def of(name: String, env: Map[String, String]): Path =
    env
      .get("XDG_CACHE_HOME")
      .filter(_.nonEmpty)
      .map(Path.of(_))
      .getOrElse(Path.of(sys.props("user.home"), ".cache"))
      .resolve("mediawiki4s")
      .resolve(name)
