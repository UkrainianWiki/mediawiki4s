package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

import scala.util.Using

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream

/** A made-up content file in the form of Wikimedia's exports, whose pages are given as XML
  * ([[MadeExport.page]]).
  */
final case class MadeExport(pages: Vector[String]):

  def xml: String = pages.mkString(MadeExport.Head, "", MadeExport.End)

  /** The file as published, but in blocks of 100 kB, so that a small one has many. */
  def bzip2: Array[Byte] = MadeExport.bzip2(xml.getBytes(UTF_8))

object MadeExport:

  /** The smallest size of a bzip2 file's blocks, in units of 100 kB. */
  private val SmallestBlocks = 1

  private val Base36 = 36

  /** What stands before the first page. */
  val Head: String =
    """<mediawiki xmlns="http://www.mediawiki.org/xml/export-0.11/" version="0.11" xml:lang="uk">
      |  <siteinfo>
      |    <sitename>Приклад</sitename>
      |    <dbname>examplewiki</dbname>
      |    <base>https://example.org/wiki/Example</base>
      |    <generator>MediaWiki Content File Export 0.0.0</generator>
      |    <case>first-letter</case>
      |    <namespaces>
      |      <namespace key="-1" case="first-letter">Спеціальна</namespace>
      |      <namespace key="0" case="first-letter" />
      |      <namespace key="1" case="first-letter">Обговорення</namespace>
      |      <namespace key="4" case="first-letter">Приклад</namespace>
      |    </namespaces>
      |  </siteinfo>
      |""".stripMargin

  /** What stands after the last page. */
  val End: String = "</mediawiki>\n"

  /** An ordinary page of the main namespace. */
  def page(id: Long, title: String, text: String): String =
    val bytes = text.getBytes(UTF_8)
    s"""  <page>
       |    <title>${escaped(title)}</title>
       |    <ns>0</ns>
       |    <id>$id</id>
       |    <revision>
       |      <id>${id + 7000}</id>
       |      <parentid>${id + 6000}</parentid>
       |      <timestamp>2026-01-02T03:04:05Z</timestamp>
       |      <contributor>
       |        <username>ExampleUser</username>
       |        <id>1001</id>
       |      </contributor>
       |      <comment>example</comment>
       |      <origin>${id + 7000}</origin>
       |      <model>wikitext</model>
       |      <format>text/x-wiki</format>
       |      <text bytes="${bytes.length}" sha1="${sha1(
        bytes
      )}" xml:space="preserve">""".stripMargin +
      escaped(text) +
      s"""</text>
         |      <sha1>${sha1(bytes)}</sha1>
         |    </revision>
         |  </page>
         |""".stripMargin

  /** One bzip2 stream in blocks of 100 kB. */
  def bzip2(bytes: Array[Byte]): Array[Byte] =
    val packed = ByteArrayOutputStream()
    Using.resource(BZip2CompressorOutputStream(packed, SmallestBlocks))(_.write(bytes))
    packed.toByteArray

  private def escaped(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

  /** The SHA-1 in base 36, in 31 digits, as the exports write it. */
  private def sha1(bytes: Array[Byte]): String =
    val digest = BigInteger(1, MessageDigest.getInstance("SHA-1").digest(bytes))
    digest.toString(Base36).reverse.padTo(31, '0').reverse
