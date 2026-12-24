package ua.org.wikimedia.mediawiki4s.bots

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import scala.jdk.StreamConverters.*

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** What must hold of a bot's files of texts: what they get wrong is found here and not in a run. */
trait MessagesBehaviours extends Matchers with EitherValues:
  this: AnyFlatSpec =>

  private val English = "en"

  /** The language code of the notes for translators. */
  private val Notes = "qqq"
  private val Metadata = "@metadata"
  private val Extension = ".json"
  private val KeyOfLine = "^\t\"([^\"]+)\":".r
  private val Param = """\$([1-9])""".r

  /** The files beside `anchor` for `languages`, English among them, against the bot's `keys`. The
    * texts named in `inWords` say in words what English fills in, so a translation may leave a
    * value out.
    */
  def filesOfTexts(
      anchor: Class[?],
      languages: Vector[String],
      keys: Vector[MessageKey],
      inWords: Set[MessageKey] = Set.empty
  ): Unit =
    val all = languages :+ Notes
    val names = keys.map(_.key)

    def textOf(language: String, key: MessageKey): Option[MessageText] =
      Messages.read(anchor, language).get(key.key).map(MessageText.parse(_, language).value)

    def params(language: String, key: MessageKey): Option[Set[Int]] =
      textOf(language, key).map(_.params)

    it should "be those of the bot's languages, and the notes for translators" in {
      val folder = Path.of(anchor.getResource("i18n").toURI)
      Files.list(folder).toScala(Vector).map(_.getFileName.toString).toSet shouldBe
        all.map(_ + Extension).toSet
    }

    it should "have each text of the bot in English, with a note for translators, and no other" in {
      names.distinct shouldBe names
      for language <- Vector(English, Notes) do
        withClue(s"$language: ")(Messages.read(anchor, language).keySet shouldBe names.toSet)
      for language <- languages do
        withClue(s"$language: ")((Messages.read(anchor, language).keySet -- names) shouldBe empty)
    }

    it should "be indented by tabs, and give each key once and in the bot's order" in {
      for language <- all do
        val file = Path.of(anchor.getResource(s"i18n/$language$Extension").toURI)
        val written = Files
          .readString(file, UTF_8)
          .linesIterator
          .flatMap(KeyOfLine.findFirstMatchIn(_).map(_.group(1)))
          .toVector
        val own = Messages.read(anchor, language).keySet
        withClue(s"$language: ") {
          written.diff(written.distinct) shouldBe empty
          written.filter(names.contains) shouldBe names.filter(own)
          written.toSet shouldBe own + Metadata
        }
    }

    it should "have texts that can be read" in {
      for language <- languages; (key, text) <- Messages.read(anchor, language) do
        withClue(s"$language, $key: ")(MessageText.parse(text, language).isRight shouldBe true)
    }

    it should "fill in what the bot gives, no more and no less, and say so to translators" in {
      val notes = Messages.read(anchor, Notes)
      for key <- keys do
        val filled = key.values.indices.map(_ + 1).toSet
        withClue(s"${key.key}: ") {
          params(English, key) shouldBe Some(filled)
          Param.findAllMatchIn(notes(key.key)).map(_.group(1).toInt).toSet shouldBe filled
          for language <- languages; own <- params(language, key) do
            withClue(s"$language: ") {
              if inWords(key) then (own -- filled) shouldBe empty else own shouldBe filled
            }
        }
    }

    it should "have plurals only of the values that are numbers" in {
      for language <- languages; key <- keys; text <- textOf(language, key) do
        val numbers = key.values.zipWithIndex.collect { case (MessageValue.Number, i) => i + 1 }
        withClue(s"$language, ${key.key}: ")((text.counted -- numbers) shouldBe empty)
    }
