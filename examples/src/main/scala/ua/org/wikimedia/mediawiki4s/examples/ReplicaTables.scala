package ua.org.wikimedia.mediawiki4s.examples

/** The README's snippets of the wiki replicas and ToolsDB. Compiled, never run. */
object ReplicaTables:

  def redirects(): Unit =
    import scala.concurrent.duration.*
    import ua.org.wikimedia.mediawiki4s.dumps.tables.PageTable
    import ua.org.wikimedia.mediawiki4s.replicas.Replicas

    val wiki = Replicas.fromEnv().within(10.minutes).wiki("uk.wikiquote")
    println(s"the copy is ${wiki.lag.toSeconds} s behind the wiki")

    val fields = PageTable.namespace ++ PageTable.title ++ PageTable.isRedirect
    val pages = wiki.read(PageTable)(fields)
    pages.take(10).foreach(page => println(s"${page.namespace.value}: ${page.title}"))
    val redirects = pages.foldLeft(0)((sum, page) => if page.isRedirect then sum + 1 else sum)
    println(s"$redirects redirects")

  def lookups(): Unit =
    import java.time.Instant
    import ua.org.wikimedia.mediawiki4s.replicas.Replicas
    import ua.org.wikimedia.mediawiki4s.title.{CategoryName, FileName, Namespace, Title, TitleText}
    import ua.org.wikimedia.mediawiki4s.user.UserName

    val replicas = Replicas.fromEnv()
    val wiki = replicas.wiki("uk.wikiquote")
    val from = Instant.parse("2026-01-01T00:00:00Z")
    val until = Instant.parse("2026-02-01T00:00:00Z")

    val pages = wiki.pagesByTitle(Seq(Title(Namespace.Main, TitleText("Example page"))))
    val first = wiki.firstRevisions(pages.values.map(_.id).toSeq)
    first.foreach((page, revision) => println(s"$page began at ${revision.record.timestamp}"))

    val edits = wiki.revisionsBy(Seq(UserName("ExampleUser")), from, until).toVector
    val deltas = edits.flatMap(_.delta)
    println(s"${edits.size} edits, ${deltas.sum} bytes in the ${deltas.size} whose change is known")
    val reverted = wiki.tagsOf(edits.map(_.record.revId)).values.count(_.contains("mw-reverted"))
    println(s"$reverted of them were reverted")
    val tagged = wiki.revisionsMentioning("#example", from, until).toVector
    println(s"${tagged.size} edits with the hashtag")

    val members = wiki.categoryMembers(CategoryName("Example category"), Namespace.Main).toVector
    val template = Title(Namespace.Template, TitleText("Example"))
    val withTemplate = wiki.embeddedIn(template).foreach(_ => ())
    println(s"${members.size} articles in the category, $withTemplate pages with the template")

    val commons = replicas.wiki("commons.wikimedia")
    val files = commons.uploads(Seq(FileName("Example.jpg")))
    files.values.flatMap(_.first).flatMap(_.contributor).foreach(who => println(s"first by $who"))

  def notes(): Unit =
    import scala.util.Using
    import ua.org.wikimedia.mediawiki4s.replicas.ToolsDb

    val notes = ToolsDb.fromEnv().dataSource("notes")
    Using.resource(notes.getConnection) { connection =>
      Using.resource(connection.prepareStatement("INSERT INTO note (body) VALUES (?)")) { insert =>
        insert.setString(1, "Example")
        println(s"${insert.executeUpdate()} row written")
      }
    }
