package ua.org.wikimedia.mediawiki4s.examples

/** The README's edit history snippet. Compiled, never run. */
object EditHistory:

  def byNamespace(): Unit =
    import java.time.ZoneOffset
    import scala.collection.mutable
    import sttp.client4.DefaultSyncBackend
    import ua.org.wikimedia.mediawiki4s.dumps.Http
    import ua.org.wikimedia.mediawiki4s.dumps.history.{HistoryFiles, HistoryStore}
    import ua.org.wikimedia.mediawiki4s.title.Namespace

    val store = HistoryStore(HistoryStore.defaultFolder(sys.env))
    val files = HistoryFiles(Http(DefaultSyncBackend()), store)
    files.versions.headOption.foreach { version =>
      // the last month the newest version covers
      val from = version.month.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant
      val edits = mutable.Map.empty[Option[Namespace], Int].withDefaultValue(0)
      // the files that may hold its edits: here one, the wiki's only file
      val parts =
        files.parts(version, "uk.wikiquote").filter(_.name.span.overlaps(from, version.until))
      parts.foreach { part =>
        println(s"${part.name.fileName}, size in bytes: ${part.size.fold("unknown")(_.toString)}")
        // the file is downloaded the first time only
        val read = files.file(part).revisions(from, version.until)(row => edits(row.namespace) += 1)
        println(s"${read.revisions} edits, and ${read.deleted} deleted ones not given")
      }
      edits.foreach {
        case (Some(namespace), count) => println(s"namespace ${namespace.value}: $count")
        case (None, count)            => println(s"pages the file gives no namespace for: $count")
      }
    }
