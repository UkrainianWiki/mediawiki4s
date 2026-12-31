package ua.org.wikimedia.mediawiki4s.examples

/** The snippets of the migration guide, one method each. Compiled, never run. */
object Migration:

  import scala.concurrent.duration.*
  import sttp.client4.DefaultSyncBackend
  import sttp.shared.Identity
  import ua.org.wikimedia.mediawiki4s.{AssertAs, Wiki, WikiConfig}
  import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
  import ua.org.wikimedia.mediawiki4s.id.PageId
  import ua.org.wikimedia.mediawiki4s.modules.*
  import ua.org.wikimedia.mediawiki4s.session.Credentials
  import ua.org.wikimedia.mediawiki4s.title.{Category, FileName, PageRef, PageTitle}

  private val wiki: Wiki[Identity] = Wiki("commons.wikimedia.org")

  def login(): Unit =
    val wiki = Wiki("commons.wikimedia.org")
    val me = wiki.session.login(Credentials.fromEnv.get)
    println(s"Logged in as ${me.user.wire}")

  def generatorWithProps(): Unit =
    val rows = wiki.query
      .generator(CategoryMembers(Category("Example files")))
      .prop(Info())
      .prop(Revisions(Revisions.ids ++ Revisions.timestamp))
      .prop(ImageInfo(ImageInfo.timestamp ++ ImageInfo.url))
      .pages
    println(rows.take(100))

  def idsThenDetails(ids: Seq[PageId]): Unit =
    val rows = wiki.query
      .pageIds(ids)
      .prop(Info())
      .prop(Revisions(Revisions.ids ++ Revisions.timestamp))
      .pages
    println(rows.all)

  def cheapListing(): Unit =
    val changes = wiki.pages.revisionIds(CategoryMembers(Category("Example files")))
    println(changes.all)

  def deleted(titles: Seq[PageTitle], ids: Seq[PageId]): Unit =
    println(wiki.pages.exists(titles))
    println(wiki.query.pageIds(ids).pages.all)

  def text(): Unit =
    println(wiki.pages.text(PageTitle("Commons:Sandbox")))
    println(
      wiki.pages.texts(Seq(PageTitle("Commons:Sandbox"), PageTitle("Commons:Village pump"))).all
    )

  def history(): Unit =
    val fields = Revisions.ids ++ Revisions.timestamp ++ Revisions.user
    println(wiki.pager(Revisions.history(PageTitle("Commons:Sandbox"), fields)).take(50))

  def save(): Unit =
    println(wiki.pages.save(PageTitle("User:ExampleUser/Sandbox"), "Text", "Summary"))

  def edit(): Unit =
    println(wiki.pages.edit(PageTitle("User:ExampleUser/Sandbox"), "Summary")(_ + "\nA line."))

  def section(): Unit =
    println(wiki.pages.addSection(PageTitle("User talk:ExampleUser"), "Heading", "Text", "Summary"))

  def upload(bytes: Array[Byte]): Unit =
    val options = UploadOptions(ignoreWarnings = true)
    println(wiki.pages.upload(FileName("Example.png"), bytes, "Description", "Comment", options))

  def users(): Unit =
    import ua.org.wikimedia.mediawiki4s.user.UserName
    println(wiki.pager(Users.byNames(Seq(UserName("ExampleUser"), UserName("ExampleBot")))).all)
    println(wiki.pager(UserContribs.byUser(UserName("ExampleUser"))).take(50))
    println(wiki.pager(AllUsers()).take(50))

  def globalUserInfo(): Unit =
    import ua.org.wikimedia.mediawiki4s.user.UserName
    import ua.org.wikimedia.mediawiki4s.wikimedia.GlobalUserInfo
    println(wiki.call(GlobalUserInfo.byName(UserName("ExampleUser"))))

  def subcategories(): Unit =
    val params = CategoryMembersParams(PageRef.category(Category("Example files")))
      .`type`(CategoryMembersParams.Type.Subcat)
    println(wiki.pager(CategoryMembers(params)).all)

  def transclusions(): Unit =
    println(wiki.pager(EmbeddedIn(PageTitle("Template:Example"))).all)

  def links(): Unit =
    val rows = wiki.query
      .titles(Seq(PageTitle("Commons:Sandbox")))
      .prop(Links())
      .prop(LangLinks())
      .pages
    println(rows.all)

  def handBuilt(): Unit =
    val response = wiki.request(
      ApiRequest(
        "query",
        "list" -> ParamValue.Single("random"),
        "rnnamespace" -> ParamValue.Single("0")
      )
    )
    println(response.body)

  def switches(): Unit =
    val config = WikiConfig
      .forHost("commons.wikimedia.org")
      .copy(dryRun = true, writeInterval = 30.seconds)
    println(Wiki(config, DefaultSyncBackend()).config.maxConcurrent)

  def assertBot(): Unit =
    val config = WikiConfig.forHost("commons.wikimedia.org").copy(assertAs = AssertAs.Bot)
    println(Wiki(config, DefaultSyncBackend()).config.assertAs)
