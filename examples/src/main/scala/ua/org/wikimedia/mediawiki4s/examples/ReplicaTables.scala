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
