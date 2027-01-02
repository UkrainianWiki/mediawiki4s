package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.ZoneOffset

import ua.org.wikimedia.mediawiki4s.id.{EntityId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.{CategoryLink, Span, WikiSyntax, Wikitext}

/** An extension's tag, `<ref name="a">…</ref>`, written in a page or made by `#tag`.
  *
  * @param name
  *   as it is written, so maybe in capitals
  * @param attributeText
  *   what the opening tag has after its name
  * @param attributes
  *   those that `#tag` was given, in place of a text; the tags in them are written out
  * @param content
  *   `None` for a tag that closes itself (`<ref />`); it may hold marks of other tags
  * @param close
  *   the closing tag, empty without one
  */
final case class Tag(
    name: String,
    attributeText: String,
    attributes: Vector[(String, String)],
    content: Option[String],
    close: String
)

/** What an expansion has asked its [[PageSource]] for: when nothing of this changes, and the wiki's
  * [[ExpansionSite]] neither, the result stays the same.
  *
  * @param pages
  *   the pages that were put in and the redirects that led to them, with the revision that the
  *   source told
  * @param missing
  *   the pages that were called and are not there
  * @param askedFor
  *   the pages of `#ifexist` and, for the HTML of a page, those that it has links to; a file by its
  *   name with `Media:`
  * @param notKnown
  *   the pages that the source did not know about, so that a call stayed as it is written or a link
  *   looks as one to a page that is there
  * @param readsTime
  *   whether the time was read
  * @param tables
  *   the tables of Commons that modules read, by their names there, with their revisions there
  * @param missingTables
  *   the tables that modules asked for and Commons does not have
  * @param readsItself
  *   whether a module read the page's own text as the source has it, which is not among `pages`, as
  *   MediaWiki does not count it among the page's templates
  * @param entities
  *   what the page took of Wikidata. The items that only the `qid` of a formula names are not among
  *   them, as MediaWiki does not record them, so a page that is kept by this list is not made anew
  *   when such an item changes.
  * @param sized
  *   the pages of which the page tells the size, or when and by whom they were saved, and that are
  *   not among `pages`, whether they are there or not: MediaWiki counts them among its templates
  * @param guarded
  *   the pages whose protection the page asked for, whether they are there or not
  * @param readsNumbers
  *   whether the page asked for what the wiki counts
  * @param disambiguations
  *   the pages of which a module asked whether they are of disambiguation, the page itself too:
  *   MediaWiki counts the others among its templates
  * @param categories
  *   the categories that the page asked the size of, whether it was told or not
  * @param works
  *   the index pages of which the page asked for the scans, which change with the index page and
  *   with the file of the work
  * @param clockOffset
  *   how far the wiki's clocks were from UTC, when the page tells the time at which a page was
  *   saved: that is written by the clocks as they are set at the expansion, so it changes with
  *   summer time
  */
final case class Used(
    pages: Map[PageTitle, Option[RevisionId]],
    missing: Set[PageTitle],
    askedFor: Set[PageTitle],
    notKnown: Set[PageTitle],
    readsTime: Boolean,
    tables: Map[TitleText, Option[RevisionId]],
    missingTables: Set[TitleText],
    readsItself: Boolean,
    entities: Set[EntityUse],
    sized: Set[PageTitle],
    guarded: Set[PageTitle],
    readsNumbers: Boolean,
    disambiguations: Set[PageTitle],
    categories: Set[PageTitle],
    works: Set[PageTitle],
    clockOffset: Option[ZoneOffset]
)

/** What a page took of an item or a property of Wikidata, as Wikibase records it.
  *
  * @param aspect
  *   `L.uk` the label in Ukrainian, `D.uk` the description, `C.P31` the statements of a property,
  *   `CQR.P31` those with their qualifiers or references, `S` the links to other wikis, `T` the
  *   link to this one, `O` anything else, as whether it is there, and `X` all; without a language
  *   or a property, all of them
  */
final case class EntityUse(entity: EntityId, aspect: String)

/** What was told of a file while a page was expanded.
  *
  * @param isOfPage
  *   whether it counts among the files of the page when it is there: a module asked about it, and
  *   not only `{{filepath:…}}`
  */
private[wikitext] final case class ToldFile(name: FileName, answer: FileAnswer, isOfPage: Boolean)

/** An outermost call or parameter of a page: `call` where it stands in the page, `result` where the
  * text that it gave stands in [[Expansion.marked]]. One that is not `isExpanded` stands there as
  * it is written, for the reason that a [[Problem]] of the same place tells.
  */
final case class Piece(call: Span, result: Span, isExpanded: Boolean)

/** A page with its templates expanded; an [[Expander]] makes it. */
final class Expansion private[expand] (
    syntax: WikiSyntax,
    /** The tags of the page and of its templates, in the order in which they were read. */
    val tags: Vector[Tag],
    /** The text with a mark in the place of each tag, which `n` in `…-0000000n-QINU…`, a
      * hexadecimal number, gives the place of in [[tags]]. One tag has several marks when a
      * template without arguments is called again. A mark like `…--item-0--QINU…` stands for no tag
      * but for MediaWiki's comment that a template was left out, or for an image that a module made
      * (`mw.svg`); [[text]] has them.
      */
    val marked: String,
    /** The page as `Special:ExpandTemplates` and `action=expandtemplates` give it, without
      * comments: with its tags written out.
      */
    val text: String,
    /** The calls whose text is not MediaWiki's, in the order of the page. */
    val problems: Vector[Problem],
    val used: Used,
    /** The key by which categories sort the page, `{{DEFAULTSORT:…}}`. As in MediaWiki it has a
      * mark, as [[marked]] has, where the page gave a tag in it.
      */
    val defaultSort: Option[String],
    /** The title that the page shows for its own, `{{DISPLAYTITLE:…}}`, as HTML: its tags closed,
      * and only those that a title may have.
      */
    val displayTitle: Option[String],
    /** The places that the page tells of (`{{#coordinates:}}`): the primary one, then the others in
      * the order of the page.
      */
    val coordinates: Vector[Coordinates],
    /** The page's outermost calls, in its order. */
    val pieces: Vector[Piece],
    /** What the marks in [[marked]] stand for. */
    private[wikitext] val marks: Marks,
    /** The files that calls asked about, by the names they asked by, in that order. */
    private[wikitext] val files: Vector[ToldFile],
    /** Where the sections of the page begin in its own text. */
    private[wikitext] val sections: SectionStarts
):

  /** The categories of the page, those that templates add among them. */
  lazy val categories: Vector[CategoryLink] = Wikitext.parse(text, syntax).categories
