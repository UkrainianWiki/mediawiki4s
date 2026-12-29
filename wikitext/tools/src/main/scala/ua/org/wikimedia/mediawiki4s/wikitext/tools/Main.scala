package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.title.MarkupWords
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Answers

/** `answers {folder}`: writes our answers beside MediaWiki's, in `answers` of the folder
  * `parser-features`: `ours.jsonl` to the cases for names, `ours-languages.jsonl` to those for
  * languages, `saved.jsonl`, what the saved pages of our modules' tests tell of a name, and
  * `saved-others.jsonl`, how many of them tell of none.
  */
object Main:

  private val MediaWiki = "mediawiki-1.47.jsonl"
  private val Answered = "answers"
  private val Languages = "languages"
  private val Usage = 2

  def main(args: Array[String]): Unit = args.toVector match
    case Vector("answers", folder) =>
      written(Path.of(folder)).foreach: (file, lines) =>
        Files.write(Path.of(folder, Answered, file), lines.asJava)
        println(s"$file: ${lines.size} lines") // scalafix:ok DisableSyntax.println
    case _ =>
      System.err.println("usage: answers {folder}") // scalafix:ok DisableSyntax.println
      sys.exit(Usage)

  /** Each file of ours and its lines. */
  def written(folder: Path): Vector[(String, Vector[String])] =
    val words = WikiWords.in(folder.resolve("siteinfo"))
    val answers = folder.resolve(Answered)
    val saved = SavedCases.all
    Vector(
      "ours.jsonl" -> answersTo(answers.resolve(MediaWiki), words).map(ujson.write(_)),
      "ours-languages.jsonl" -> languagesIn(answers.resolve(Languages))
        .flatMap(inLanguage(_, words)),
      "saved.jsonl" -> saved.flatMap(_.counts).map(one => ujson.write(one.toJson)),
      "saved-others.jsonl" -> saved.map(one => ujson.write(one.others.toJson))
    )

  private def inLanguage(file: Path, words: MarkupWords): Vector[String] =
    val language = file.getFileName.toString.stripSuffix(".jsonl")
    answersTo(file, words).map: answer =>
      ujson.write(ujson.Obj.from(("language" -> ujson.Str(language)) +: answer.value.toVector))

  private def answersTo(file: Path, words: MarkupWords): Vector[ujson.Obj] =
    val lines = Files.readAllLines(file).asScala.toVector
    val ours = OurAnswers(Answers.read(lines.take(1).iterator), words)
    lines.drop(1).map(line => ours.of(ujson.read(line)))

  private def languagesIn(folder: Path): Vector[Path] =
    Using.resource(Files.list(folder))(_.iterator.asScala.toVector.sorted)
