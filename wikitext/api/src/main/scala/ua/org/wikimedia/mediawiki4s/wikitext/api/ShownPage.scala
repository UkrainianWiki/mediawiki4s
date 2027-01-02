package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.Instant

import scala.annotation.nowarn

import ua.org.wikimedia.mediawiki4s.modules.generated.ParseParams.Prop
import ua.org.wikimedia.mediawiki4s.title.*
import ua.org.wikimedia.mediawiki4s.wikitext.Span
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.*
import ua.org.wikimedia.mediawiki4s.wikitext.languagenames.AllLanguageNames
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LanguageNaming

/** Renders the page `title` and tells what is asked of it, in the order and the form of MediaWiki's
  * answers.
  */
final private[api] class ShownPage(
    wiki: ServedWiki,
    renderer: HtmlRenderer,
    expander: Expander,
    titles: Titles,
    links: LooseLinks,
    frame: PageFrame,
    title: Title,
    now: Instant
):

  import ShownPage.*

  private val language = wiki.site.general.lang
  private val name = titles.pageTitle(title)

  def of(text: String, state: PageState, asked: ParseAsked): Shown =
    val redirect = titles.redirect(text, wiki.site.syntax)
    val start = redirect.fold(0)((_, after) => after)
    if !asked.props.exists(OfRendering) then Shown(None, Vector.empty, Vector.empty, Vector.empty)
    else
      CalledPages.tell(wiki, name, text)
      val page = renderer.render(name, text.substring(start), now, state)
      val target = redirect.map((title, _) => title)
      val html =
        Option.when(asked.props(Prop.Text))("text" -> Told.Words(htmlOf(page, target, asked)))
      Shown(
        html,
        factsOf(page, target, asked.props),
        Option.when(asked.props(Prop.Properties))("properties" -> propertiesOf(page)).toVector,
        page.problems.map: one =>
          one.copy(call = Span(one.call.start + start, one.call.end + start))
      )

  private def htmlOf(page: Rendered, target: Option[Title], asked: ParseAsked): String =
    val contents = if asked.hasContents then PageView.Contents.Box else PageView.Contents.Nothing
    val inside = renderer.viewed(page, PageView(contents, asked.hasEditLinks, None))
    val whole = target.fold("")(frame.redirect) + inside
    asked.wrapper.fold(whole)(renderer.wrapped(whole, _))

  /** Some of them are deprecated in MediaWiki, whose API answers them all the same. */
  @nowarn("cat=deprecation")
  private def factsOf(
      page: Rendered,
      target: Option[Title],
      props: Set[Prop]
  ): Vector[(String, Told)] =
    def when(prop: Prop)(told: => (String, Told)) = Option.when(props(prop))(told)
    lazy val categories = ofAll(page)
    def linked = page.links ++ target.filter(isHere).map(titles.pageTitle)
    def called =
      val used = page.used
      (used.pages.keySet ++ used.missing ++ used.sized ++ (used.disambiguations - name) ++
        used.works).toVector.sortBy(_.value)
    def files = page.files.map(file => underscored(file.value))
    Vector(
      when(Prop.Langlinks)("langlinks" -> Told.Rows(page.languageLinks.map(toLanguage))),
      when(Prop.Categories)("categories" -> Told.Rows(categories.map(toCategory))),
      when(Prop.Categorieshtml)("categorieshtml" -> Told.Words(boxOf(categories))),
      when(Prop.Links)("links" -> linksOf(linked)),
      when(Prop.Templates)("templates" -> linksOf(called)),
      when(Prop.Images)("images" -> Told.texts(files)),
      when(Prop.Externallinks)("externallinks" -> Told.texts(page.webLinks)),
      when(Prop.Sections)("sections" -> Told.Rows(page.sections.map(toSection))),
      when(Prop.Tocdata)("tocdata" -> contentsOf(page.sections)),
      Option.when(props(Prop.Sections) || props(Prop.Tocdata)):
        "showtoc" -> Told.Flag(page.hasContents)
      ,
      when(Prop.Parsewarnings)("parsewarnings" -> Told.Rows(Vector.empty)),
      when(Prop.Parsewarningshtml)("parsewarningshtml" -> Told.Rows(Vector.empty)),
      when(Prop.Displaytitle)("displaytitle" -> Told.text(displayTitleOf(page))),
      when(Prop.Subtitle)("subtitle" -> Told.text(frame.subtitle(title, exists))),
      when(Prop.Headitems)("headitems" -> Told.Rows(Vector.empty))
    ).flatten ++
      (if props(Prop.Modules) then modulesOf(page) else Vector.empty) ++
      Vector(
        when(Prop.Jsconfigvars)(Loaded.variables),
        when(Prop.Encodedjsconfigvars)(Loaded.encodedVariables),
        when(Prop.Indicators)("indicators" -> indicatorsOf(page)),
        when(Prop.Iwlinks)(
          "iwlinks" -> Told.Rows((page.wikiLinks ++ target.flatMap(ofWiki)).distinct.map(toWiki))
        )
      ).flatten

  /** The API takes a name that begins with `_` for one of its own and leaves it out. */
  private def indicatorsOf(page: Rendered): Told =
    Told.Pairs(
      page.indicators.filterNot(_.name.startsWith("_")).map(one => one.name -> one.html)
    )

  private def toLanguage(link: LanguageLink): Told =
    val target = Title(Namespace.Main, link.title, link.section, Some(link.prefix))
    val code = link.prefix
    Told.Fields(
      Vector("lang" -> Told.text(code), "url" -> Told.text(whole(target))) ++
        Naming.in(code, language).map("langname" -> Told.text(_)) ++
        Naming.own(code).map("autonym" -> Told.text(_)),
      Some("title" -> (link.title.value + link.section.fold("")("#" + _)))
    )

  /** Special pages are not told among the links. */
  private def isHere(target: Title): Boolean = target.interwiki.isEmpty && target.ns.value >= 0

  private def ofWiki(target: Title): Option[WikiLink] =
    target.interwiki.map(WikiLink(_, target.text))

  private def toWiki(link: WikiLink): Told =
    val target = Title(Namespace.Main, link.title, None, Some(link.prefix))
    Told.Fields(
      Vector("prefix" -> Told.text(link.prefix), "url" -> Told.text(whole(target))),
      Some("title" -> s"${link.prefix}:${link.title.value}")
    )

  /** The address of `title` with its protocol. */
  private def whole(title: Title): String =
    val address = links.addressOf(title)
    if address.startsWith("//") then s"https:$address" else address

  /** The categories of `page`, with what their own pages tell. */
  private def ofAll(page: Rendered): Vector[Category] =
    val named = page.categories.map(one =>
      one -> titles.pageTitle(Title(Namespace.Category, TitleText(one.name.value)))
    )
    val answers =
      if named.isEmpty then Map.empty else wiki.source.pages(named.map((_, name) => name))
    named.map: (one, name) =>
      answers.get(name) match
        case Some(PageAnswer.Missing)        => Category(one, isMissing = true, isHidden = false)
        case Some(PageAnswer.Found(text, _)) =>
          Category(one, isMissing = false, isHidden(name, text))
        case None => Category(one, isMissing = false, isHidden = false)

  /** A category is hidden by a switch in its text, or in a template there. */
  private def isHidden(name: PageTitle, text: String): Boolean =
    renderer.switchesOf(expander.expand(name, text, now).text)("hiddencat")

  private def toCategory(one: Category): Told =
    Told.Fields(
      Vector(
        "sortkey" -> Told.text(one.of.sortKey.getOrElse("")),
        "missing" -> Told.Flag(one.isMissing),
        "hidden" -> Told.Flag(one.isHidden)
      ).filterNot((_, told) => told == Told.Flag(false)),
      Some("category" -> underscored(one.of.name.value))
    )

  private def boxOf(categories: Vector[Category]): String =
    val (hidden, shown) = categories.partition(_.isHidden)
    def names(some: Vector[Category]) = some.map(one => TitleText(one.of.name.value))
    frame.categories(names(shown), names(hidden))

  /** By their namespaces, as MediaWiki has them. */
  private def linksOf(names: Vector[PageTitle]): Told =
    val known = if names.isEmpty then Map.empty else wiki.source.exist(names)
    val rows = names.distinct.map(name => (pageOf(name).ns.value, name)).sortBy((ns, _) => ns)
    Told.Rows(
      rows.map: (ns, name) =>
        Told.Fields(
          Vector("ns" -> Told.number(ns), "exists" -> Told.Flag(known.getOrElse(name, true))),
          Some("title" -> name.value)
        )
    )

  private def pageOf(name: PageTitle): Title =
    titles.parsed(name).getOrElse(Title(Namespace.Main, TitleText(name.value)))

  private def exists(page: Title): Boolean =
    val name = titles.pageTitle(page)
    wiki.source.exist(Vector(name)).getOrElse(name, false)

  private def toSection(one: Section): Told =
    Told.Plain(
      ujson.Obj(
        "toclevel" -> one.tocLevel,
        "level" -> one.level.toString,
        "line" -> one.line,
        "number" -> one.number,
        "index" -> one.index,
        "fromtitle" -> one.fromTitle.fold(ujson.False)(name => underscored(name.value)),
        "byteoffset" -> one.offset.fold(ujson.Null)(ujson.Num(_)),
        "anchor" -> one.anchor,
        "linkAnchor" -> one.linkAnchor
      )
    )

  private def contentsOf(sections: Vector[Section]): Told =
    val rows = sections.map: one =>
      val row = ujson.Obj(
        "tocLevel" -> one.tocLevel,
        "hLevel" -> one.level,
        "line" -> one.line,
        "number" -> one.number,
        "index" -> one.index
      )
      one.fromTitle.foreach(name => row("fromTitle") = underscored(name.value))
      one.offset.foreach(row("codepointOffset") = _)
      row("anchor") = one.anchor
      if one.linkAnchor != one.anchor then row("linkAnchor") = one.linkAnchor
      row
    Told.Plain(
      if rows.isEmpty then ujson.Null
      else ujson.Obj("sections" -> ujson.Arr.from(rows), "extensionData" -> ujson.Arr())
    )

  private def displayTitleOf(page: Rendered): String =
    page.displayTitle.getOrElse(frame.displayTitle(title, language))

  /** Told by what stands in the page, since nobody can write such classes and types but MediaWiki,
    * and by the renderer for formulas and highlighted code.
    */
  private def modulesOf(page: Rendered): Vector[(String, Told)] =
    val html = page.html
    val hasNotes = html.contains("class=\"reference\"") || html.contains("class=\"references\"")
    val scripts =
      Option.when(hasNotes)("ext.cite.ux-enhancements") ++
        page.scripts ++
        Option.when(Thumbnail.findFirstIn(html).isDefined)("mediawiki.page.media")
    val styles =
      Option.when(hasNotes)("ext.cite.styles") ++
        Option.when(html.contains("class=\"gallery mw-gallery-"))(
          "mediawiki.page.gallery.styles"
        ) ++
        Option.when(page.scripts.exists(_.startsWith("ext.math.")))("ext.math.styles") ++
        Option.when(page.scripts.contains("ext.pygments.view"))("ext.pygments")
    Loaded.modules(scripts.toVector, styles.toVector)

  private def propertiesOf(page: Rendered): Told =
    Told.Pairs(
      PageProperties.of(page.displayTitle, page.defaultSort) ++ page.switches.toVector.sorted
        .map(_ -> "")
    )

private[api] object ShownPage:

  private val Naming = LanguageNaming(AllLanguageNames)

  /** What is told of a page: its HTML, all else that is asked of it, and its properties, which come
    * last.
    */
  final case class Shown(
      html: Option[(String, Told)],
      facts: Vector[(String, Told)],
      properties: Vector[(String, Told)],
      problems: Vector[Problem]
  )

  final private case class Category(of: PageCategory, isMissing: Boolean, isHidden: Boolean)

  /** Those for which the page has to be rendered. */
  private val OfRendering: Prop => Boolean = !Set(Prop.Wikitext, Prop.Revid).contains(_)

  private val Thumbnail = "typeof=\"mw:(?:Error mw:)?File/Thumb".r

  private def underscored(name: String): String = name.replace(' ', '_')
