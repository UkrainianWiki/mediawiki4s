package ua.org.wikimedia.mediawiki4s.dumps

import java.io.ByteArrayOutputStream
import java.nio.file.{Files, Path}
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import java.util.{Comparator, HexFormat}

import scala.util.Using

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream

/** What several specs of the dumps need. */
object DumpTesting:

  /** The SHA-1 of `bytes`, as a run's status writes it. */
  def sha1(bytes: Array[Byte]): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes))

  /** The made-up `siteinfo-namespaces` file of the namespaces job, packed as the site has it. */
  lazy val SiteInfo: Array[Byte] =
    val text = Using.resource(getClass.getResourceAsStream("/siteinfo/siteinfo-namespaces.json")) {
      in => in.readAllBytes()
    }
    val bytes = ByteArrayOutputStream()
    Using.resource(GZIPOutputStream(bytes))(_.write(text))
    bytes.toByteArray

  /** `bytes` packed as one bzip2 stream in the smallest blocks, of 100 kB. */
  def bzip2(bytes: Array[Byte]): Array[Byte] =
    val packed = ByteArrayOutputStream()
    Using.resource(BZip2CompressorOutputStream(packed, SmallestBlocks))(_.write(bytes))
    packed.toByteArray

  private val SmallestBlocks = 1

  /** What `test` gives in a new folder, removed with all it holds afterwards. */
  def temporary[A](test: Path => A): A =
    val root = Files.createTempDirectory("dumps-spec")
    try test(root)
    finally
      Using.resource(Files.walk(root)) { paths =>
        paths.sorted(Comparator.reverseOrder[Path]).forEach(Files.delete(_))
      }
