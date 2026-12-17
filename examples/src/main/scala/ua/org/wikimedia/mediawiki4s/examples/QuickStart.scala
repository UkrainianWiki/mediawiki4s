package ua.org.wikimedia.mediawiki4s.examples

/** The README's quick start. Compiled, never run. */
object QuickStart:

  def run(): Unit =
    import ua.org.wikimedia.mediawiki4s.Wiki
    import ua.org.wikimedia.mediawiki4s.modules.*
    import ua.org.wikimedia.mediawiki4s.query.PageResult

    val wiki = Wiki("commons.wikimedia.org")
    val pages = wiki.query
      .generator(CategoryMembers("Category:Example files"))
      .prop(Info())
      .prop(Revisions(Revisions.ids ++ Revisions.timestamp))
      .pages
      .take(10)
    pages.foreach {
      case PageResult.Found(_, _, title, row, _) =>
        val revision = row.info.lastrevid.fold("-")(_.toString)
        println(s"$title: revision $revision, ${row.revisions.head.timestamp.toString}")
      case _ => ()
    }
    println(wiki.pages.text("Commons:Sandbox"))
