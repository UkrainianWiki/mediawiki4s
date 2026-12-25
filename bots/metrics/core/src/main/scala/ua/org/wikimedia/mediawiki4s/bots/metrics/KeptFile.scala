package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.{InputStream, OutputStream}
import java.nio.channels.ClosedByInterruptException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.{ATOMIC_MOVE, REPLACE_EXISTING}
import java.nio.file.{Files, NoSuchFileException, Path}
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.util.Using
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.dumps.Http

/** The files of the cache folder, each packed with gzip and there whole or not at all, also with
  * several runs at once.
  */
private[metrics] object KeptFile:

  private val Digest = "SHA-256"
  private val PartSuffix = ".part"

  /** A name for what `key` tells, which shows nothing of it. */
  def digest(key: String): String = digest(key.getBytes(UTF_8))

  /** The SHA-256 of `bytes`, in hex. */
  def digest(bytes: Array[Byte]): String =
    HexFormat.of.formatHex(MessageDigest.getInstance(Digest).digest(bytes))

  /** What `use` makes of the content of `path`; `None` when there is no such file, or it does not
    * read whole. A read that an interrupt cancelled says nothing about the file, so it fails.
    */
  def read[A](path: Path)(use: InputStream => A): Option[A] =
    try
      // GZIPInputStream leaves the file open when its header is not gzip's.
      Some(
        Using.resource(Files.newInputStream(path))(file =>
          Using.resource(GZIPInputStream(file))(use)
        )
      )
    catch
      case _: NoSuchFileException                     => None
      case cancelled: ClosedByInterruptException      => throw cancelled
      case NonFatal(error) if Http.interrupted(error) => throw error
      case NonFatal(_)                                => None

  /** Makes `path` of what `use` writes, beside it first and then moved into place. When that fails
    * nothing is left of it, and a file that was there stays.
    */
  def write(path: Path)(use: OutputStream => Unit): Unit =
    val folder = path.getParent
    Files.createDirectories(folder): Unit
    val part = Files.createTempFile(folder, path.getFileName.toString, PartSuffix)
    try
      // GZIPOutputStream writes a header at once, and leaves the file open when that fails.
      Using.resource(Files.newOutputStream(part))(file =>
        Using.resource(GZIPOutputStream(file))(use)
      )
      Files.move(part, path, ATOMIC_MOVE, REPLACE_EXISTING): Unit
    finally Files.deleteIfExists(part): Unit
