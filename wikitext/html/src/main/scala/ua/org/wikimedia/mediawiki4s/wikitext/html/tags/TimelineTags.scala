package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import ua.org.wikimedia.mediawiki4s.title.{FileName, FileRules}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{PageSource, Tag, TagPlace}
import ua.org.wikimedia.mediawiki4s.wikitext.html.{Timeline, Timelines}

/** `<timeline>`, on a wiki whose links begin with `protocols` and whose pictures `source` knows. */
final private[html] class TimelineTags(
    source: PageSource,
    files: FileRules,
    protocols: Vector[String]
) extends TagExtension:

  def names: Set[String] = Set(Timelines.Tag)

  def onPage(page: PageOfTags): TagsOnPage = new TagsOnPage:

    // What the source has told belongs to one page.
    private val timelines = Timelines(source, files, protocols)
    private val all = page.cell(Vector.empty[Timeline])

    def read(tag: Tag, place: TagPlace): ReadTag =
      val text = tag.content.getOrElse("")
      page.holdBeside(text.length.toLong)
      val one = Timelines.of(text, page.source(tag))
      all.set(all.value :+ one)
      val made = new OwnMade:
        def files(writing: PageWriting): Vector[FileName] = Vector.empty
        def html(writing: PageWriting): MadeHtml =
          val (html, problem) = timelines.html(one)
          MadeHtml(html, problem.toVector)
      ReadTag(Vector(page.keep(made)), Print.Source)

    def ask(): Unit = timelines.ask(all.value)
