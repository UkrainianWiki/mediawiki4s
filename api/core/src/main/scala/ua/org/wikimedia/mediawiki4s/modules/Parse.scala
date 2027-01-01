package ua.org.wikimedia.mediawiki4s.modules

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.api.ApiCall
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.model.*
import ua.org.wikimedia.mediawiki4s.query.Fields.{flag, keyed, optionalId, required}
import ua.org.wikimedia.mediawiki4s.query.{DeclaredKey, Fields, Gate, KeyFailure, RowOf}
import ua.org.wikimedia.mediawiki4s.title.{PageRef, PageTitle}

import BindingSupport.{objectOf, propParameter, wireName}

/** The parameters of `action=parse`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Parsing_wikitext
  *
  * `prop` comes from the selected fields; a `prop` set here is not sent and does not change what
  * the selection asks for. It does one thing: a value it names that the stock metadata lacks (an
  * extension's) is accepted in the selection, which otherwise refuses a value the metadata does not
  * list (`BindingSupport.propParameter`).
  */
export generated.ParseParams

/** Response tier: selected.
  *
  * A page, a revision or a text parsed: the row is a named tuple of the selected fields of the
  * `parse` object. Parse a page with [[page]], a text as it would render at a title with
  * [[fromWikitext]], anything else (`oldid`, `pageid`, `section`, `pst`, ...) with `apply`.
  *
  * `headitems` (deprecated for `headhtml`), `limitreportdata`, `parseroutput`, `redirects` and,
  * with `pst`, `psttext` have no field here: read them with `wiki.request`, the raw tier. `onlypst`
  * is refused inside `F`, before anything is sent: its answer holds only the transformed text,
  * without the title every selection reads.
  *
  * There is no `default` selection: the server's default props include some without a field here.
  * Nor is there an `apply()`: the params must name the page or the text.
  *
  * Failures are `ApiError`s: `missingtitle` (no such page), `nosuchrevid` (no such revision),
  * `nosuchsection`, `permissiondenied` (a revision whose text is hidden from this reader, asked by
  * `oldid`), `missingcontent-revid` and `missingcontent-pageid` (the content cannot be loaded).
  * {{{
  * wiki.call(Parse.page(PageTitle("Example page"), Parse.text ++ Parse.links)).text
  * }}}
  */
object Parse:

  /** The keys that the models' readers read, at their places in the `parse` object. */
  private[mediawiki4s] val keys: Vector[DeclaredKey[?]] =
    ParsedCategory.keys.map(_.at("categories[]")) ++
      ParsedLink.keys.map(_.at("links[]")) ++
      ParsedLink.keys.map(_.at("templates[]")) ++
      ParsedLanguageLink.keys.map(_.at("langlinks[]")) ++
      ParsedWikiLink.keys.map(_.at("iwlinks[]")) ++
      ParsedSection.keys

  /** Always sent: the prefixed title the text was parsed as, and the page's id, `None` when no such
    * page exists (the server sends 0, as for a text parsed at a title without a page).
    *
    * A selection of only this (or [[visibility]]) asks for no prop, so the server parses with its
    * own default props, which it then sends unread.
    */
  val title: Fields["title" *: "pageid" *: EmptyTuple, PageTitle *: Option[PageId] *: EmptyTuple] =
    required[PageTitle]("title", Gate.Always) ++ optionalId[PageId]("pageid", Gate.Always)

  /** `prop=revid`: the revision parsed, `None` for a text (the server sends it only when it parsed
    * a page or a revision, `$oldid` in `ApiParse::execute`); a request by `oldid` gets it whatever
    * the props.
    */
  val revid: Fields["revid" *: EmptyTuple, Option[RevisionId] *: EmptyTuple] =
    optionalId[RevisionId]("revid", Gate.anyOf("revid"))

  /** `prop=text`: the HTML, sent whenever asked for. */
  val text: Fields["text" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("text", Gate.anyOf("text"))

  /** `prop=wikitext`: the wikitext that was parsed (of the section, when `section` is set), sent
    * whenever asked for.
    */
  val wikitext: Fields["wikitext" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("wikitext", Gate.anyOf("wikitext"))

  /** `prop=displaytitle`: the title as displayed, HTML; the server falls back to the escaped title
    * when the text sets none, so it is always sent.
    */
  val displaytitle: Fields["displaytitle" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("displaytitle", Gate.anyOf("displaytitle"))

  /** `prop=categories`: the categories, empty when there are none. */
  val categories: Fields["categories" *: EmptyTuple, Vector[ParsedCategory] *: EmptyTuple] =
    required[Vector[ParsedCategory]]("categories", Gate.anyOf("categories"))

  /** `prop=links`: the internal links, empty when there are none. */
  val links: Fields["links" *: EmptyTuple, Vector[ParsedLink] *: EmptyTuple] =
    required[Vector[ParsedLink]]("links", Gate.anyOf("links"))

  /** `prop=templates`: the pages transcluded, empty when there are none. */
  val templates: Fields["templates" *: EmptyTuple, Vector[ParsedLink] *: EmptyTuple] =
    required[Vector[ParsedLink]]("templates", Gate.anyOf("templates"))

  /** `prop=images`: the names of the files used, without the namespace; empty when none. */
  val images: Fields["images" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("images", Gate.anyOf("images"))

  /** `prop=externallinks`: the external URLs, empty when there are none. */
  val externallinks: Fields["externallinks" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("externallinks", Gate.anyOf("externallinks"))

  /** `prop=parsewarnings`: the parser's warnings, empty when there are none. */
  val parsewarnings: Fields["parsewarnings" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("parsewarnings", Gate.anyOf("parsewarnings"))

  /** `prop=langlinks`: the language links, empty when there are none. */
  val langlinks: Fields["langlinks" *: EmptyTuple, Vector[ParsedLanguageLink] *: EmptyTuple] =
    required[Vector[ParsedLanguageLink]]("langlinks", Gate.anyOf("langlinks"))

  /** `prop=iwlinks`: the links to pages of other wikis, language links not among them; empty when
    * there are none.
    */
  val iwlinks: Fields["iwlinks" *: EmptyTuple, Vector[ParsedWikiLink] *: EmptyTuple] =
    required[Vector[ParsedWikiLink]]("iwlinks", Gate.anyOf("iwlinks"))

  /** `prop=tocdata`: the sections, empty when there are none. New in MediaWiki 1.43.6 and 1.44.3:
    * an older wiki warns and the field fails, so ask it for [[sections]]. Data that extensions add
    * to a section (`extensionData`) is not read.
    */
  val tocdata: Fields["tocdata" *: EmptyTuple, Vector[ParsedSection] *: EmptyTuple] =
    part("tocdata")(ParsedSection.ofContents)

  /** `prop=sections`: the same in its older form, which MediaWiki has deprecated for [[tocdata]].
    */
  val sections: Fields["sections" *: EmptyTuple, Vector[ParsedSection] *: EmptyTuple] =
    part("sections")(ParsedSection.ofSections)

  /** `prop=tocdata` or `prop=sections`: whether the page shows its table of contents. New in
    * MediaWiki 1.39: on an older wiki the field fails.
    */
  val showtoc: Fields["showtoc" *: EmptyTuple, Boolean *: EmptyTuple] =
    required[Boolean]("showtoc", Gate.anyOf("tocdata", "sections"))

  /** `prop=properties`: the page properties that the text sets, by their names (`defaultsort`,
    * `notoc`), a value that is not a text as JSON; empty when there are none.
    */
  val properties: Fields["properties" *: EmptyTuple, Map[String, String] *: EmptyTuple] =
    part("properties")(textsByName)

  /** `prop=indicators`: the HTML of the page status indicators, by their names; empty when there
    * are none.
    */
  val indicators: Fields["indicators" *: EmptyTuple, Map[String, String] *: EmptyTuple] =
    part("indicators")(textsByName)

  /** `prop=modules`: the ResourceLoader modules that the page needs, and those that are only
    * styles; each empty when there are none. The server warns when neither [[jsconfigvars]] nor
    * [[encodedjsconfigvars]] is selected too, since the modules may need them. Its `modulescripts`
    * is always empty and has no field.
    */
  val modules: Fields[
    "modules" *: "modulestyles" *: EmptyTuple,
    Vector[String] *: Vector[String] *: EmptyTuple
  ] =
    required[Vector[String]]("modules", Gate.anyOf("modules")) ++
      required[Vector[String]]("modulestyles", Gate.anyOf("modules"))

  /** `prop=jsconfigvars`: the variables that the page gives to its scripts, an object of whatever
    * the extensions put there.
    */
  val jsconfigvars: Fields["jsconfigvars" *: EmptyTuple, ujson.Value *: EmptyTuple] =
    required[ujson.Value]("jsconfigvars", Gate.anyOf("jsconfigvars"))

  /** `prop=encodedjsconfigvars`: the same as JSON in a text. */
  val encodedjsconfigvars: Fields["encodedjsconfigvars" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("encodedjsconfigvars", Gate.anyOf("encodedjsconfigvars"))

  /** `prop=headhtml`: the HTML from the doctype to the opening `<body>`. */
  val headhtml: Fields["headhtml" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("headhtml", Gate.anyOf("headhtml"))

  /** `prop=categorieshtml`: the HTML of the box of categories, an empty box for none. */
  val categorieshtml: Fields["categorieshtml" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("categorieshtml", Gate.anyOf("categorieshtml"))

  /** `prop=subtitle`: the HTML of the line under the title, `""` for none. New in MediaWiki 1.36:
    * on an older wiki the field fails.
    */
  val subtitle: Fields["subtitle" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("subtitle", Gate.anyOf("subtitle"))

  /** `prop=parsewarningshtml`: the warnings of [[parsewarnings]] as HTML. New in MediaWiki 1.36: on
    * an older wiki the field fails.
    */
  val parsewarningshtml: Fields["parsewarningshtml" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("parsewarningshtml", Gate.anyOf("parsewarningshtml"))

  /** `prop=limitreporthtml`: the HTML of the report on the parser's limits, `""` when there is
    * none.
    */
  val limitreporthtml: Fields["limitreporthtml" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("limitreporthtml", Gate.anyOf("limitreporthtml"))

  /** `prop=parsetree`: the XML of the preprocessor's tree. The server refuses it for a page that is
    * not wikitext (`notwikitext`).
    */
  val parsetree: Fields["parsetree" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("parsetree", Gate.anyOf("parsetree"))

  /** The HTML of the edit summary of the parameter `summary`, or of the one that a new section
    * (`section=new`) gets from its `sectiontitle`; `None` without one, for an empty one too.
    */
  val parsedsummary: Fields["parsedsummary" *: EmptyTuple, Option[String] *: EmptyTuple] =
    BindingSupport.optionalBy[String]("parsedsummary", Gate.Always, "parsedsummary")(summary =>
      Option(summary.str).filter(_.nonEmpty)
    )

  /** Always sent when they apply: the revision parsed (by `oldid`, by a reader allowed to see it)
    * has its text hidden (`textdeleted`), from administrators too (`textsuppressed`). The server
    * reads both from the revision itself, whatever the props.
    */
  val visibility: Fields[
    "textdeleted" *: "textsuppressed" *: EmptyTuple,
    Boolean *: Boolean *: EmptyTuple
  ] =
    flag("textdeleted", Gate.Always) ++ flag("textsuppressed", Gate.Always)

  /** The page `title` parsed, as stored; a redirect is parsed as itself (set `redirects` through
    * `apply` to follow it).
    */
  def page[N <: Tuple, V <: Tuple](title: PageTitle, fields: Fields[N, V]): ApiCall[RowOf[N, V]] =
    apply(fields, ParseParams().source(ParseParams.Source.Page(PageRef.Title(title))))

  /** The wikitext `text` parsed as it would render at `title`, as wikitext whatever the title's
    * content model.
    */
  def fromWikitext[N <: Tuple, V <: Tuple](
      text: String,
      title: PageTitle,
      fields: Fields[N, V]
  ): ApiCall[RowOf[N, V]] =
    apply(
      fields,
      ParseParams()
        .source(ParseParams.Source.Text(text, Some(title), None))
        .contentmodel(ParseParams.Contentmodel.Wikitext)
    )

  /** `params` must name what to parse: its `source`, a page, a revision or a text. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: ParseParams
  ): ApiCall[RowOf[N, V]] =
    val meta = ParseParams.meta
    ApiCall {
      val onlypst = wireName(meta, "onlypst")
      if params.contains(onlypst) then
        throw IllegalArgumentException(
          s"$onlypst is set: its answer holds only the transformed text, without the title a " +
            "selection reads; send it with wiki.request"
        )
      meta.request(propParameter(meta, fields, params.toParams))
    }(response =>
      KeyFailure.within(meta.name)(fields.decode(objectOf(response.body("parse"), meta.name)))
    )

  /** The field of `prop=name`, whose key is the same, read by `read`; an answer without the key and
    * a value that does not read fail naming the field.
    */
  private def part[A](name: String & Singleton)(
      read: ujson.Value => A
  ): Fields[name.type *: EmptyTuple, A *: EmptyTuple] =
    keyed(name, Gate.anyOf(name), Vector(name)): obj =>
      val value = obj.value.getOrElse(
        name,
        throw IllegalArgumentException(s"field $name: key $name is absent")
      )
      try read(value)
      catch case NonFatal(cause) => throw IllegalArgumentException(s"field $name: $cause", cause)

  /** An object of texts by name; an empty array is read as an empty object. */
  private def textsByName(value: ujson.Value): Map[String, String] = value match
    case ujson.Arr(items) if items.isEmpty => Map.empty
    case texts                             =>
      texts.obj.iterator.map((name, text) => name -> text.strOpt.getOrElse(text.render())).toMap
