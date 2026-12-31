package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.io.*
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Period
import ua.org.wikimedia.mediawiki4s.cache.KeptFile
import ua.org.wikimedia.mediawiki4s.dumps.history.{HistoryVersion, PartName}
import ujson.*

/** All that an [[EditIndex]] depends on: the `files` of `wiki` at `version`, each with its size in
  * bytes, and what was `wanted` of them.
  */
private[metrics] final case class PickedFrom(
    version: HistoryVersion,
    wiki: String,
    files: Vector[(PartName, Long)],
    wanted: Vector[Wanted]
):

  /** The question as one line of JSON, the same for the same question: whatever has no order is
    * sorted, and what is wanted twice is there once.
    */
  def text: String =
    Obj(
      "format" -> Num(KeptEdits.Format),
      "version" -> Str(version.text),
      "wiki" -> Str(wiki),
      "files" -> Arr.from(
        files
          .map((name, size) => name.fileName -> size)
          .sorted
          .map((name, size) => Arr(name, whole(size)))
      ),
      "wanted" -> Arr.from(wanted.distinct.map(textOf).sortBy(_.render()))
    ).render()

  // Every field is named in these two patterns, so that a new one does not compile until it is
  // written too: an index would else be taken for a question that it does not answer.

  private def textOf(one: Wanted): Value = one match
    case Wanted(Period(from, until), pages, tags, accounts, works, editors) =>
      Obj(
        "from" -> Str(from.toString),
        "until" -> Str(until.toString),
        "pages" -> Arr.from(pages.toVector.map(_.value).sorted.map(whole)),
        "tags" -> Arr.from(tags.toVector.map(_.text).sorted),
        "accounts" -> Arr.from(accounts.toVector.map(_.value).sorted.map(whole)),
        "works" -> works.fold[Value](Null)(textOf),
        "editors" -> Bool(editors)
      )

  private def textOf(works: WantedWorks): Value = works match
    case WantedWorks(WorksRead(pages, titles), all) =>
      Obj(
        "namespace" -> Num(pages.value),
        "titles" -> Arr.from(titles.toVector.sorted),
        "all" -> Bool(all)
      )

  /** A number as its text: JSON's own are not exact for the largest. */
  private def whole(number: Long): Value = Str(number.toString)

/** What was picked of the edit history files, kept in `folder` for a later run, which then needs no
  * pass over them. A file of a version does not change, so its age does not matter.
  *
  * Each question has a file of its own, of lines of JSON packed with gzip: the whole question with
  * the number of the form, then what [[EditIndex.lines]] gives, then how many lines these are. The
  * name has the version and a digest of the question, so no account or title; the file does hold
  * account names. It is there whole or not at all, also with two runs at once. One that does not
  * read whole, or is of another question or form, is as none, and the next [[keep]] replaces it.
  * Nothing is removed.
  */
private[metrics] final class KeptEdits(folder: Path):
  import KeptEdits.*

  /** The index of the very same question, when there is one. */
  def find(question: PickedFrom): Option[EditIndex] =
    KeptFile.read(pathOf(question))(indexIn(_, question)).flatten

  /** Whether there is a file for the very same question, which may still not read whole. */
  def seemsToHave(question: PickedFrom): Boolean = Files.isRegularFile(pathOf(question))

  /** Keeps `index` as the answer to `question`. A failure to write it leaves what there was. */
  def keep(question: PickedFrom, index: EditIndex): Unit =
    KeptFile.write(pathOf(question))(put(_, question, index))

  private def pathOf(question: PickedFrom): Path =
    folder.resolve(s"${question.version.text}-${KeptFile.digest(question.text)}$Extension")

private[metrics] object KeptEdits:

  /** The number of the stored form. It has to be another one when the form changes, and also when a
    * pass over the same files would pick something else or mean something else by it: how a row is
    * read, a hashtag found, a level told. KeptEditsSpec shows the form and what is picked of a
    * small file, and fails when either changes there.
    */
  val Format: Int = 4

  private val Extension = ".jsonl.gz"

  /** What the last line begins with, as no other does. */
  private val End = "end "

  private def endOf(count: Int): String = s"$End${count.toString}"

  private def put(file: OutputStream, question: PickedFrom, index: EditIndex): Unit =
    val out = BufferedWriter(OutputStreamWriter(file, UTF_8))
    def line(text: String): Unit =
      out.write(text)
      out.write('\n')
    line(question.text)
    val count = index.lines.foldLeft(0) { (count, text) =>
      line(text)
      count + 1
    }
    line(endOf(count))
    out.flush()

  /** The index in `file`, read to its end, where gzip's own checksum is; `None` when the file is of
    * another question, or lacks lines or its end.
    */
  private def indexIn(file: InputStream, question: PickedFrom): Option[EditIndex] =
    val in = BufferedReader(InputStreamReader(file, UTF_8))
    val lines = Iterator.continually(Option(in.readLine())).takeWhile(_.nonEmpty).flatten
    if !lines.nextOption().contains(question.text) then None
    else
      val (kept, end) = lines.span(!_.startsWith(End))
      val (index, count) = EditIndex.ofLines(question.wanted, kept)
      Option.when(end.toVector == Vector(endOf(count)))(index)
