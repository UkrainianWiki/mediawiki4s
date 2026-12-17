package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ApiCall
import ua.org.wikimedia.mediawiki4s.model.ParsedCategory
import ua.org.wikimedia.mediawiki4s.model.ParsedLink
import ua.org.wikimedia.mediawiki4s.query.Fields
import ua.org.wikimedia.mediawiki4s.query.Fields.flag
import ua.org.wikimedia.mediawiki4s.query.Fields.optionalId
import ua.org.wikimedia.mediawiki4s.query.Fields.required
import ua.org.wikimedia.mediawiki4s.query.Gate
import ua.org.wikimedia.mediawiki4s.query.RowOf

import BindingSupport.objectOf
import BindingSupport.propParameter
import BindingSupport.wireName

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
  * The props without a field here (`langlinks`, `sections`, `tocdata`, `iwlinks`, `properties`,
  * `modules`, `headhtml`, ...) and `parsedsummary` are read with `wiki.request`, the raw tier.
  * `onlypst` is refused inside `F`, before anything is sent: its answer holds only the transformed
  * text, without the title every selection reads.
  *
  * Failures are `ApiError`s: `missingtitle` (no such page), `nosuchrevid` (no such revision),
  * `nosuchsection`, `permissiondenied` (a revision whose text is hidden from this reader, asked by
  * `oldid`), `missingcontent-revid` and `missingcontent-pageid` (the content cannot be loaded).
  * {{{
  * wiki.call(Parse.page("Example page", Parse.text ++ Parse.links)).text
  * }}}
  */
object Parse:

  /** Always sent: the prefixed title the text was parsed as, and the page's id, `None` when no such
    * page exists (the server sends 0, as for a text parsed at a title without a page).
    *
    * A selection of only this (or [[visibility]]) asks for no prop, so the server parses with its
    * own default props, which it then sends unread.
    */
  val title: Fields["title" *: "pageid" *: EmptyTuple, String *: Option[Long] *: EmptyTuple] =
    required[String]("title", Gate.Always) ++ optionalId("pageid", Gate.Always)

  /** `prop=revid`: the revision parsed, `None` for a text (the server sends it only when it parsed
    * a page or a revision, `$oldid` in `ApiParse::execute`); a request by `oldid` gets it whatever
    * the props.
    */
  val revid: Fields["revid" *: EmptyTuple, Option[Long] *: EmptyTuple] =
    optionalId("revid", Gate.anyOf("revid"))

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
  def page[N <: Tuple, V <: Tuple](title: String, fields: Fields[N, V]): ApiCall[RowOf[N, V]] =
    apply(fields, ParseParams().page(title))

  /** The wikitext `text` parsed as it would render at `title`, as wikitext whatever the title's
    * content model.
    */
  def fromWikitext[N <: Tuple, V <: Tuple](
      text: String,
      title: String,
      fields: Fields[N, V]
  ): ApiCall[RowOf[N, V]] =
    apply(
      fields,
      ParseParams().text(text).title(title).contentmodel(ParseParams.Contentmodel.Wikitext)
    )

  /** `params` must name what to parse (`page`, `pageid`, `oldid`, or `text` with a `title`). */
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
    }(response => fields.decode(objectOf(response.body("parse"), meta.name)))
