package ua.org.wikimedia.mediawiki4s.wikitext.tools

import java.nio.file.{Files, Path}

import scala.concurrent.duration.FiniteDuration
import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.dumps.TableFile
import ua.org.wikimedia.mediawiki4s.dumps.pages.PageFile
import ua.org.wikimedia.mediawiki4s.title.MarkupWords
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Answers

/** `answers {folder}`: writes our answers beside MediaWiki's, in `answers` of the folder
  * `parser-features`: `ours.jsonl` to the cases for names, `ours-languages.jsonl` to those for
  * languages, `saved.jsonl`, what the saved pages of our modules' tests tell of a name, and
  * `saved-others.jsonl`, how many of them tell of none, `saved-pages.jsonl`, which pages with an
  * expanded text tell of which name, `ours-probes.jsonl` to the probes of the short table, and
  * `ours-trees.jsonl` to the cases about trees.
  *
  * `official {asked} {out}`: writes our answers to MediaWiki's own tests ([[OfficialAnswers]]),
  * which `parser-features/official.py asked` wrote.
  *
  * `count {folder of dumps} {siteinfo} {out}`: writes which names of its markup a wiki uses
  * ([[MarkupCount]]), from the folder `{wiki}/{date}` of a run, whose `dumpstatus.json` tells the
  * files of its pages, and the wiki's answer in `parser-features/siteinfo`. With a fourth argument
  * the pages are all files of that folder, those of another export of the same time.
  *
  * `faults {siteinfo} {out} {sample} {every} {drawn} {seed} {file of pages}…`: writes what is
  * broken in the articles whose ids `every` divides ([[CountFaults]]), and to `sample`, as JSON
  * lines, up to `drawn` faults of each kind with the text around them. Keep that file out of the
  * repository.
  */
object Main:

  private val MediaWiki = "mediawiki-1.47.jsonl"
  private val Trees = "trees-1.47.jsonl"
  private val Answered = "answers"
  private val Languages = "languages"
  private val Usage = 2

  /** The saved pages whose answer is the text with its templates expanded, and not HTML. */
  private val ExpandedText = Set("expansions", "expansions in English", "modules", "items")

  def main(args: Array[String]): Unit = args.toVector match
    case Vector("answers", folder) =>
      written(Path.of(folder)).foreach: (file, lines) =>
        Files.write(Path.of(folder, Answered, file), lines.asJava)
        println(s"$file: ${lines.size} lines") // scalafix:ok DisableSyntax.println
    case Vector("official", asked, out) =>
      Files.write(Path.of(out), official(Path.of(asked)).asJava): Unit
    case Vector("count", dumps, siteInfo, out) =>
      Files.write(Path.of(out), counted(Path.of(dumps), Path.of(siteInfo)).asJava): Unit
    case Vector("count", dumps, siteInfo, out, pages) =>
      val files = filesIn(Path.of(pages))
      Files.write(Path.of(out), counted(Path.of(dumps), Path.of(siteInfo), files).asJava): Unit
    case Vector("faults", siteInfo, out, sample, every, drawn, seed, pages*) =>
      val wiki = CountedWiki.read(ujson.read(Files.readString(Path.of(siteInfo))))
      val found = CountFaults(wiki, processors, every.toInt, drawn.toInt, seed.toInt)
        .of(pages.toVector.map(file => PageFile(Path.of(file))))
      val name = Path.of(siteInfo).getFileName.toString.stripSuffix(".json")
      Files.write(Path.of(out), found.lines(name).asJava)
      Files.write(Path.of(sample), found.sample.map(one => ujson.write(one.toJson)).asJava): Unit
    case _ =>
      System.err.println(
        "usage: answers {folder} | official {asked} {out} | count {folder of dumps} {siteinfo} {out} [{folder of pages}]" +
          " | faults {siteinfo} {out} {sample} {every} {drawn} {seed} {file of pages}…"
      ) // scalafix:ok DisableSyntax.println
      sys.exit(Usage)

  private def processors: Int = Runtime.getRuntime.availableProcessors

  /** Our answers to the official tests in `asked`. */
  def official(asked: Path, patience: FiniteDuration = OfficialAnswers.Patience): Vector[String] =
    OfficialAnswers.to(linesOf(asked).map(ujson.read(_)), patience).map(ujson.write(_))

  /** The count of the run in `folder`. */
  def counted(folder: Path, siteInfo: Path): Vector[String] =
    val status = ujson.read(Files.readString(folder.resolve("dumpstatus.json")))
    val job = status("jobs")("articlesdump")
    val state = job("status").str
    require(state == "done", s"the job articlesdump of this run is not done: $state")
    val names = job("files").obj.keys.toVector.sorted
    counted(folder, siteInfo, names.map(folder.resolve))

  /** The count by the tables in `folder` and the pages of `files`. */
  def counted(folder: Path, siteInfo: Path, files: Vector[Path]): Vector[String] =
    val date = folder.getFileName.toString
    val wiki = folder.getParent.getFileName.toString
    def table(name: String) = TableFile(folder.resolve(s"$wiki-$date-$name.sql.gz"))
    MarkupCount(
      CountedWiki.read(ujson.read(Files.readString(siteInfo))),
      processors
    ).of(files.map(PageFile(_)), table("templatelinks"), table("linktarget")).lines(wiki, date)

  /** Each file of ours and its lines. */
  def written(folder: Path): Vector[(String, Vector[String])] =
    val words = WikiWords.in(folder.resolve("siteinfo"))
    val answers = folder.resolve(Answered)
    val saved = SavedCases.all
    Vector(
      "ours.jsonl" -> answersTo(answers.resolve(MediaWiki), words).map(ujson.write(_)),
      "ours-languages.jsonl" -> filesIn(answers.resolve(Languages))
        .flatMap(inLanguage(_, words)),
      "saved.jsonl" -> saved.flatMap(_.counts).map(one => ujson.write(one.toJson)),
      "saved-others.jsonl" -> saved.map(one => ujson.write(one.others.toJson)),
      "saved-pages.jsonl" -> saved
        .filter(one => ExpandedText.contains(one.others.from))
        .flatMap(_.pages)
        .map(page => ujson.write(page.toJson)),
      "ours-probes.jsonl" -> toProbes(folder, words),
      "ours-trees.jsonl" -> trees(answers.resolve(Trees)),
      "ours-runs.jsonl" -> runs(folder)
    )

  /** Each probe is asked on the wiki of its language, of which MediaWiki answered the cases too. */
  private def toProbes(folder: Path, words: MarkupWords): Vector[String] =
    val probes = linesOf(folder.resolve("cases/probes.jsonl")).map(ujson.read(_))
    val ofLanguage = probes
      .map(_("language").str)
      .distinct
      .map: language =>
        val file = folder.resolve(Answered).resolve(Languages).resolve(s"$language.jsonl")
        language -> OurAnswers(Answers.read(linesOf(file).take(1).iterator), words)
    val ours = ofLanguage.toMap
    probes.map(probe => ujson.write(ours(probe("language").str).ofProbe(probe)))

  /** What a program does with a page, on the Ukrainian wiki. */
  private def runs(folder: Path): Vector[String] =
    val file = folder.resolve(Answered).resolve(Languages).resolve("uk.jsonl")
    val ours = OurRuns(Answers.read(linesOf(file).take(1).iterator))
    linesOf(folder.resolve("cases/runs.jsonl")).map(line => ujson.write(ours.of(ujson.read(line))))

  /** The cases about trees, which MediaWiki answered on a wiki of their own. */
  private def trees(file: Path): Vector[String] =
    val lines = linesOf(file)
    val ours = OurTrees(Answers.read(lines.take(1).iterator).site.syntax)
    lines.drop(1).map(line => ujson.write(ours.of(ujson.read(line))))

  private def inLanguage(file: Path, words: MarkupWords): Vector[String] =
    val language = file.getFileName.toString.stripSuffix(".jsonl")
    answersTo(file, words).map: answer =>
      ujson.write(ujson.Obj.from(("language" -> ujson.Str(language)) +: answer.value.toVector))

  private def answersTo(file: Path, words: MarkupWords): Vector[ujson.Obj] =
    val lines = linesOf(file)
    val ours = OurAnswers(Answers.read(lines.take(1).iterator), words)
    lines.drop(1).map(line => ours.of(ujson.read(line)))

  private def linesOf(file: Path): Vector[String] =
    Files.readAllLines(file).asScala.toVector

  private def filesIn(folder: Path): Vector[Path] =
    Using.resource(Files.list(folder))(_.iterator.asScala.toVector.sorted)
