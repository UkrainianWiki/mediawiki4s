package ua.org.wikimedia.mediawiki4s.dumps

import java.nio.file.{Files, Path}
import java.security.MessageDigest
import java.util.{Comparator, HexFormat}

import scala.util.Using

/** What several specs of the dumps need. */
object DumpTesting:

  /** The SHA-1 of `bytes`, as a run's status writes it. */
  def sha1(bytes: Array[Byte]): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes))

  /** Runs `test` in a new folder, removed with all it holds afterwards. */
  def temporary(test: Path => Unit): Unit =
    val root = Files.createTempDirectory("dumps-spec")
    try test(root)
    finally
      Using.resource(Files.walk(root)) { paths =>
        paths.sorted(Comparator.reverseOrder[Path]).forEach(Files.delete(_))
      }
