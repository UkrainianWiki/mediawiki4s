package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.nio.charset.StandardCharsets.UTF_8

import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{Cards, Rendered}
import ua.org.wikimedia.mediawiki4s.bots.popular.review.ReviewTable
import ua.org.wikimedia.mediawiki4s.bots.popular.{Labels, Render}
import ua.org.wikimedia.mediawiki4s.bots.ui.Response

/** The ended count's files as downloads, made when they are asked for and the same as a write's:
  * `list/{format}`, `table` and `cards/{file}`.
  */
private[ui] final class Downloads(workspace: Workspace):

  private val NotFound = 404
  private val Conflict = 409

  /** The file `path` names, 404 for another name; 409 with why there is none: before a count has
    * ended, for a list the review holds back and for cards that cannot be drawn.
    */
  def apply(path: Vector[String]): Response = path match
    case Vector("list", value) =>
      WritePage.format(value).fold(unknown) { format =>
        workspace.publishable.fold(
          why => Response.refused(Conflict, why.mkString("; ")),
          run =>
            val labels = Labels.forWiki(run.options.wiki)
            file(
              WriteFiles.of(run.options, format).list,
              Render.list(run.reviewed.list, format, labels, run.options.flag)
            )
        )
      }
    case Vector("table") =>
      workspace.stage match
        case Stage.Counted(run) =>
          file(
            WriteFiles.of(run.options, run.options.format).table,
            ReviewTable.write(run.table, run.options.allTraffic)
          )
        case _ => Response.refused(Conflict, Workspace.CountFirst)
    case Vector("cards", name) if Downloads.CardFiles.contains(name) =>
      workspace.previews.fold(
        Response.refused(Conflict, _),
        rendered => card(rendered, name).fold(unknown)(file(name, _))
      )
    case _ => unknown

  private def card(rendered: Rendered, name: String): Option[String] =
    rendered.svgs.find(_.fileName == name).map(_.svg).orElse {
      Option.when(name == Cards.Sheet)(rendered.sheet)
    }

  private def unknown: Response = Response.refused(NotFound, "not found")

  /** `text` for the browser to save as `name`, whose letters are ASCII: a wiki's id and dates. */
  private def file(name: String, text: String): Response =
    val extension = name.drop(name.lastIndexOf('.') + 1)
    Response.file(Downloads.Types.getOrElse(extension, Downloads.Text), name, text.getBytes(UTF_8))

private[ui] object Downloads:

  /** The names of the cards' files. */
  val CardFiles: Vector[String] = Cards.fileNames

  private val Text = "text/plain; charset=utf-8"

  private val Types = Map(
    "svg" -> "image/svg+xml",
    "csv" -> "text/csv; charset=utf-8",
    "tsv" -> "text/tab-separated-values; charset=utf-8"
  )

  /** Whether `path` can name a file, for the methods its address takes. */
  def named(path: Vector[String]): Boolean = path match
    case Vector("list", value) => WritePage.format(value).nonEmpty
    case Vector("table")       => true
    case Vector("cards", name) => CardFiles.contains(name)
    case _                     => false
