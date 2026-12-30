package ua.org.wikimedia.mediawiki4s.examples

/** The quick start of the root's README. Compiled, never run. */
object QuickStart:

  def run(): Unit =
    import ua.org.wikimedia.mediawiki4s.Wiki
    import ua.org.wikimedia.mediawiki4s.modules.*
    import ua.org.wikimedia.mediawiki4s.query.PageResult
    import ua.org.wikimedia.mediawiki4s.title.{Category, PageTitle}

    val wiki = Wiki("commons.wikimedia.org")
    val pages = wiki.query
      .generator(CategoryMembers(Category("Example files")))
      .prop(Info())
      .prop(Revisions(Revisions.ids ++ Revisions.timestamp))
      .pages
      .take(10)
    pages.foreach {
      case PageResult.Found(_, _, title, row, _) =>
        val revision = row.info.lastrevid.value
        println(s"$title: revision $revision, ${row.revisions.head.timestamp}")
      case _ => ()
    }
    println(wiki.pages.text(PageTitle("Commons:Sandbox")))
