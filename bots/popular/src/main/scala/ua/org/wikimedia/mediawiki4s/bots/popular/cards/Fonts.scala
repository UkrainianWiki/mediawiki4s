package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.nio.file.{Files, Path, StandardCopyOption}
import java.security.MessageDigest
import java.util.HexFormat

import scala.util.control.NonFatal

import sttp.client4.UriContext
import sttp.model.Uri

/** The cards' typefaces, fetched once from pinned addresses and kept beside the dumps' counts. */
object Fonts:

  /** A font file at an address fixed to one commit, with the SHA-256 it must have. */
  final case class Pinned(face: Face, uri: Uri, sha256: String):
    def fileName: String = uri.path.lastOption.getOrElse(face.family)

  private val Montserrat =
    "https://raw.githubusercontent.com/JulietaUla/Montserrat/" +
      "555facfb2a18c72c3c0380f0d9c0f060453a9058/fonts/ttf"
  private val NotoSans =
    "https://raw.githubusercontent.com/notofonts/notofonts.github.io/" +
      "949d4047b178e37fe4d09647acaa064fb86bdbcc/fonts/NotoSans/hinted/ttf"

  /** Montserrat ([[Look.Blue]]) and Noto Sans ([[Look.Codex]]), both under the SIL Open Font
    * Licence.
    */
  val All: Vector[Pinned] = Vector(
    Pinned(
      Look.Blue.regular,
      uri"$Montserrat/Montserrat-Medium.ttf",
      "dae47428bb041f9716604e0e07b5b0c8585b3bdd8183362f75c69fe7bb3cfaf4"
    ),
    Pinned(
      Look.Blue.bold,
      uri"$Montserrat/Montserrat-Bold.ttf",
      "bc6e854971cea46b463be6f9eef4d9cd52f51cfc1fc0dd90c9d3e6483dc0ec61"
    ),
    Pinned(
      Look.Blue.italic,
      uri"$Montserrat/Montserrat-MediumItalic.ttf",
      "b544641c1fde7c5228a26ddade08870a9c1dc7426446828fc8aa8acab2521a45"
    ),
    Pinned(
      Look.Codex.regular,
      uri"$NotoSans/NotoSans-Regular.ttf",
      "478c558ea716033cd60c03438f628dfa75694dcf6b5f6d505a2f05fd2b4f3823"
    ),
    Pinned(
      Look.Codex.bold,
      uri"$NotoSans/NotoSans-Bold.ttf",
      "1df075a380fc7cb898acf64c1f7b3b4dd780de3caa860178bf929de35817a913"
    ),
    Pinned(
      Look.Codex.italic,
      uri"$NotoSans/NotoSans-Italic.ttf",
      "467e3f89eeca4108bb8710a2b9e0cf2281ac56d5b0609211a83776d0505eecb5"
    )
  )

  def load(folder: Path, fetch: Fetch): Map[Face, Array[Byte]] = load(folder, fetch, All)

  /** Each pinned font from `folder` when kept there whole, else fetched, checked and kept. A font
    * that does not match its checksum throws, and is not kept.
    */
  def load(folder: Path, fetch: Fetch, pinned: Vector[Pinned]): Map[Face, Array[Byte]] =
    Files.createDirectories(folder)
    pinned.map { font =>
      val file = folder.resolve(font.fileName)
      val kept = Option
        .when(Files.isRegularFile(file))(Files.readAllBytes(file))
        .filter(sha256(_) == font.sha256)
      font.face -> kept.getOrElse(fetched(font, file, fetch))
    }.toMap

  private def fetched(font: Pinned, file: Path, fetch: Fetch): Array[Byte] =
    val bytes =
      try fetch.bytes(font.uri)
      catch
        case NonFatal(e) =>
          throw CardsFailure(s"font ${font.fileName} not fetched: ${Cards.describe(e)}", Some(e))
    if sha256(bytes) != font.sha256 then
      throw CardsFailure(s"font ${font.fileName} does not match its pinned checksum")
    val part = Files.createTempFile(file.getParent, font.fileName, ".part")
    Files.write(part, bytes)
    Files.move(part, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    bytes

  private def sha256(bytes: Array[Byte]): String =
    HexFormat.of.formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
