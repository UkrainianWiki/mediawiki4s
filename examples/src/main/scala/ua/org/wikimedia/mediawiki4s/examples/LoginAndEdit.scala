package ua.org.wikimedia.mediawiki4s.examples

/** The login and edit snippets of `api/core/README.md`. Compiled, never run. */
object LoginAndEdit:

  def editSandbox(): Unit =
    import ua.org.wikimedia.mediawiki4s.Wiki
    import ua.org.wikimedia.mediawiki4s.modules.EditError
    import ua.org.wikimedia.mediawiki4s.session.Credentials
    import ua.org.wikimedia.mediawiki4s.title.PageTitle

    val wiki = Wiki("test.wikipedia.org")
    Credentials.fromEnv match
      case None              => println("Set MEDIAWIKI4S_BOT_USER and MEDIAWIKI4S_BOT_PASSWORD")
      case Some(credentials) =>
        val me = wiki.session.login(credentials)
        println(s"Logged in as ${me.user.wire}")
        try println(wiki.pages.edit(PageTitle("Sandbox"), "Add a line")(_ + "\nA line."))
        catch case EditError.Conflict(info) => println(s"Edit conflict: $info")

  def dryRun(): Unit =
    import sttp.client4.DefaultSyncBackend
    import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}
    import ua.org.wikimedia.mediawiki4s.title.PageTitle

    val config = WikiConfig.forHost("test.wikipedia.org").copy(dryRun = true)
    val wiki = Wiki(config, DefaultSyncBackend())
    println(wiki.pages.save(PageTitle("Sandbox"), "Text", "Summary"))
