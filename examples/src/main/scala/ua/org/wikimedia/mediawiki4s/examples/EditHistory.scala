package ua.org.wikimedia.mediawiki4s.examples

/** The README's edit history snippet. Compiled, never run. */
object EditHistory:

  def byNamespace(): Unit =
    import java.time.ZoneOffset
    import scala.collection.mutable
    import sttp.client4.DefaultSyncBackend
    import ua.org.wikimedia.mediawiki4s.dumps.Http
    import ua.org.wikimedia.mediawiki4s.dumps.history.{HistoryFiles, HistoryStore, PartSpan}
    import ua.org.wikimedia.mediawiki4s.title.Namespace

    val store = HistoryStore(HistoryStore.defaultFolder(sys.env))
    val files = HistoryFiles(Http(DefaultSyncBackend()), store)
    files.versions.headOption.foreach { version =>
      // the last month the newest version covers, and the file that holds it
      val month = version.month
      val part = files
        .parts(version, "uk.wikiquote")
        .find(_.name.span match
          case PartSpan.AllTime     => true
          case PartSpan.OfYear(of)  => of == month.getYear
          case PartSpan.OfMonth(of) => of == month)
      part.foreach { file =>
        val size = file.size.fold("unknown")(_.toString)
        println(s"${file.name.fileName}, size in bytes: $size")
        val edits = mutable.Map.empty[Option[Namespace], Int].withDefaultValue(0)
        val from = month.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant
        // the file is downloaded the first time only
        val read = files.file(file).revisions(from, version.until)(row => edits(row.namespace) += 1)
        println(s"$month: ${read.revisions} edits, and ${read.deleted} deleted ones not given")
        edits.foreach {
          case (Some(namespace), count) => println(s"namespace ${namespace.value}: $count")
          case (None, count)            => println(s"pages the file gives no namespace for: $count")
        }
      }
    }
