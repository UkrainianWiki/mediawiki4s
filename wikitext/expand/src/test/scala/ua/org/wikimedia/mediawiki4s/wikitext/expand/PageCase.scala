package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.collection.immutable.VectorMap

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.record.FileFacts
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax

/** A page to expand, the texts of the other pages of its wiki in their order, and the wiki's files:
  * a line of what `scripts/wikitext-truth.sh` reads. Any other file is missing. `messages` has
  * texts of the interface, `None` for one that the wiki lacks. It lacks the labels of a group of
  * footnotes that are not among them; of any other nothing is known. `models` has the content
  * models of pages whose titles do not tell them; without one a page holds wikitext.
  */
final case class PageCase(
    id: String,
    title: String,
    text: String,
    pages: Map[String, String],
    files: Map[FileName, FileFacts] = Map.empty,
    messages: Map[String, Option[String]] = Map.empty,
    models: Map[String, String] = Map.empty
):

  /** Its pages, which have their numbers and those of their revisions in their order, as
    * `Truth.php` gives them.
    */
  def source: PageSource = sourceOf(PageSource.of(_))

  /** The same, which knows the redirects of a wiki with `syntax`. */
  def source(syntax: WikiSyntax): PageSource = sourceOf(PageSource.of(_, syntax))

  private def sourceOf(make: Map[PageTitle, String] => PageSource): PageSource =
    // The tables of Commons are not pages of this wiki
    val texts = pages.collect:
      case (name, text) if !name.startsWith("Data:") => PageTitle(name) -> text
    val numbers = texts.keys.zipWithIndex.map((title, n) => title -> PageId(n + 1L)).toMap
    val source = make(texts)
    new PageSource:
      export source.exist
      override def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
        source
          .pages(titles)
          .map:
            case (title, PageAnswer.Found(text, _)) =>
              title -> PageAnswer.Found(text, numbers.get(title).map(id => RevisionId(id.value)))
            case other => other
      override def linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage] =
        source.linked(titles)
      override def ids(titles: Vector[PageTitle]): Map[PageTitle, PageId] =
        numbers.view.filterKeys(titles.contains).toMap
      override def models(titles: Vector[PageTitle]): Map[PageTitle, String] =
        titles
          .map(title => title -> PageCase.this.models.getOrElse(title.value, "wikitext"))
          .toMap
      override def filesExist(names: Vector[FileName]): Map[FileName, Boolean] =
        names.map(name => name -> PageCase.this.files.contains(name)).toMap
      override def data(titles: Vector[TitleText]): Map[TitleText, PageAnswer] =
        titles
          .map: title =>
            title -> PageCase.this.pages
              .get(s"Data:${title.value}")
              .fold(PageAnswer.Missing)(PageAnswer.Found(_, None))
          .toMap
      override def messages(keys: Vector[String]): Map[String, MessageAnswer] =
        val told = PageCase.this.messages ++ keys
          .filter(_.startsWith(CiteMessages.ofGroup("")))
          .filterNot(PageCase.this.messages.contains)
          .map(_ -> None)
        told.view
          .filterKeys(keys.contains)
          .mapValues(_.fold(MessageAnswer.Missing)(MessageAnswer.Found(_)))
          .toMap
      override def files(names: Vector[FileName]): Map[FileName, FileAnswer] =
        names
          .map(name => name -> PageCase.this.files.get(name))
          .map((name, facts) => name -> facts.fold(FileAnswer.Missing)(FileAnswer.Found(_)))
          .toMap

  /** Without `files` when there are none: PHP would write them back as an empty list. */
  def toJson: ujson.Obj =
    val page = ujson.Obj(
      "id" -> id,
      "title" -> title,
      "text" -> text,
      "pages" -> ujson.Obj.from(
        pages.toVector.sortBy((name, _) => name).map((name, text) => name -> ujson.Str(text))
      )
    )
    if files.nonEmpty then
      val sorted = files.toVector.sortBy((name, _) => name.value)
      page("files") = ujson.Obj.from(sorted.map((name, facts) => name.value -> json(facts)))
    page

  private def json(facts: FileFacts): ujson.Obj = ujson.Obj(
    "name" -> facts.name.value,
    "width" -> facts.width,
    "height" -> facts.height,
    "mime" -> facts.mime,
    "repository" -> facts.repository,
    "languages" -> facts.languages.toVector.sorted
  )

object PageCase:

  /** The page of a line that `scripts/wikitext-truth.sh` read or wrote. */
  def of(json: ujson.Value): PageCase = PageCase(
    json("id").str,
    json("title").str,
    json("text").str,
    VectorMap.from(json("pages").obj.view.mapValues(_.str)),
    json.obj
      .get("files")
      .fold(Map.empty): files =>
        files.obj.map((name, one) => FileName(name) -> facts(name, one)).toMap,
    // MediaWiki writes `[]` when there are none.
    json.obj.get("messages").flatMap(_.objOpt).fold(Map.empty)(_.view.mapValues(_.strOpt).toMap),
    json.obj.get("models").flatMap(_.objOpt).fold(Map.empty)(_.view.mapValues(_.str).toMap)
  )

  private def facts(asked: String, json: ujson.Value): FileFacts = FileFacts(
    FileName(json.obj.get("name").fold(asked)(_.str)),
    json("repository").str,
    json("width").num.toInt,
    json("height").num.toInt,
    json("mime").str,
    json.obj.get("size").fold(1000L)(_.num.toLong),
    json.obj.get("length").fold(0.0)(_.num),
    json.obj.get("pages").map(_.num.toInt),
    json.obj.get("languages").fold(Set.empty)(_.arr.map(_.str).toSet)
  )
