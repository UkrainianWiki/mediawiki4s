package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}

/** The parser functions that write a page's name, or a part of it, and the variables that do so for
  * the page itself. Each has a second form for an address, with an `e` after its name.
  */
private[expand] object PageNames:

  /** The namespaces' names, which are written as they are. */
  private val Spaces: Map[String, (Title, Titles) => String] = Map(
    "namespace" -> ((title, titles) => spaceOf(title, titles)),
    "talkspace" -> ((title, titles) => talk(title).fold("")(spaceOf(_, titles))),
    "subjectspace" -> ((title, titles) => spaceOf(title.subject, titles))
  )

  /** The pages' names, in which what means something in a page's text is written as codes. */
  private val Pages: Map[String, (Title, Titles) => String] = Map(
    "pagename" -> ((title, _) => title.text.value),
    "fullpagename" -> ((title, titles) => titles.format(title)),
    "subpagename" -> ((title, titles) => titles.lastPart(title)),
    "basepagename" -> ((title, titles) => titles.withoutLastPart(title)),
    "rootpagename" -> ((title, titles) => titles.firstPart(title)),
    "talkpagename" -> ((title, titles) => talk(title).fold("")(titles.format)),
    "subjectpagename" -> ((title, titles) => titles.format(title.subject))
  )

  private val OfTitle: Map[String, (Title, Run) => String] =
    val spaces = Spaces.toVector.flatMap: (id, name) =>
      forms(id, (title, run) => name(title, run.titles), (text, _) => text)
    val pages = Pages.toVector.flatMap: (id, name) =>
      forms(id, (title, run) => name(title, run.titles), (text, run) => run.escaped(text))
    (spaces ++ pages :+ ("namespacenumber" -> ((title: Title, _: Run) =>
      title.ns.value.toString
    ))).toMap

  private def forms(id: String, name: (Title, Run) => String, written: (String, Run) => String) =
    Vector(
      id -> ((title: Title, run: Run) => written(name(title, run), run)),
      s"${id}e" -> ((title: Title, run: Run) => written(Urls.ofPage(name(title, run)), run))
    )

  val ById: Map[String, PlainCall => Result] =
    OfTitle.map: (id, name) =>
      id -> ((call: PlainCall) =>
        Result.Text(call.run.titles.read(call.first).fold("")(name(_, call.run)))
      )
    ++ Map(
      "ns" -> ((call: PlainCall) => space(call).fold(Result.NotFound)(Result.Text(_))),
      "nse" -> ((call: PlainCall) =>
        space(call).fold(Result.NotFound)(name => Result.Text(Urls.ofPage(name)))
      )
    )

  val Variables: Map[String, Run => String] =
    OfTitle.map((id, name) => id -> ((run: Run) => name(run.page, run)))

  /** The talk page of `title`, or itself when it is one. */
  private def talk(title: Title): Option[Title] =
    Option
      .when(title.interwiki.isEmpty && title.ns.value >= 0)(title.talk.getOrElse(title))

  private def spaceOf(title: Title, titles: Titles): String = titles.nameOf(title.ns).getOrElse("")

  /** The name of the namespace that a call names, by its number or by any of its names. */
  private def space(call: PlainCall): Option[String] =
    val number = PhpNumber.whole(call.first)
    val titles = call.run.titles
    if number != 0 || PhpNumber.looselyEqual(call.first, "0") then
      Some(
        Option.when(number.isValidInt)(Namespace(number.toInt)).flatMap(titles.nameOf).getOrElse("")
      )
    else
      Option
        .unless(NotInName.findFirstIn(call.first).isDefined)(call.first)
        .flatMap(titles.namespace)
        .map(titles.nameOf(_).getOrElse(""))

  /** Blanks that no name of a namespace has: MediaWiki does not take them away here. */
  private val NotInName = "^[ _]|[ _]{2}|[ _]$".r
