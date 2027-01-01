package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.modules.generated.ExpandTemplatesParams.Prop
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{
  Expander,
  Expansion,
  OwnRevision,
  PageState,
  Purpose
}

/** Answers `action=expandtemplates` (`ApiExpandTemplates`). */
final private[api] class ExpandAnswer(wiki: ServedWiki, pages: AskedPages, expander: Expander):

  import ExpandAnswer.*

  def of(asked: ExpandAsked, now: Instant): Either[ApiFailure, Made] =
    pages
      .context(Action, asked.title, asked.revision)
      .map: context =>
        val state = context.saved.fold(PageState.Unsaved)(_.state(OwnRevision.OfSource))
        def expansion =
          CalledPages.tell(wiki, context.title, asked.text)
          expander.expansionOf(
            context.title,
            asked.text,
            now,
            Some(state),
            Purpose.Text(asked.keepsComments)
          )
        asked.props match
          case None =>
            val one = expansion
            made(Told.Fields(Vector.empty, Some("wikitext" -> one.text)), context, Some(one))
          case Some(props) if props.isEmpty => made(Told.Fields(Vector.empty), context, None)
          case Some(props)                  =>
            val one = expansion
            made(Told.Fields(told(one, props)), context, Some(one))

  private def made(told: Told, context: Context, expansion: Option[Expansion]): Made =
    Made(Action, told, context.warning.toVector, expansion.fold(Vector.empty)(_.problems))

  private def told(expansion: Expansion, props: Set[Prop]): Vector[(String, Told)] =
    def when(prop: Prop)(fields: => Vector[(String, Told)]) =
      if props(prop) then fields else Vector.empty
    val properties = PageProperties.of(expansion.displayTitle, expansion.defaultSort)
    when(Prop.Properties):
      Option.when(properties.nonEmpty)("properties" -> Told.Pairs(properties)).toVector
    ++ when(Prop.Volatile)(Vector("volatile" -> Told.Flag(false)))
    ++ when(Prop.Ttl):
      Option.when(expansion.used.readsTime)("ttl" -> Told.number(ShortestLife)).toVector
    ++ when(Prop.Wikitext)(Vector("wikitext" -> Told.text(expansion.text)))
      ++ when(Prop.Modules)(Loaded.modules(Vector.empty, Vector.empty))
      ++ when(Prop.Jsconfigvars)(Vector(Loaded.variables))
      ++ when(Prop.Encodedjsconfigvars)(Vector(Loaded.encodedVariables))

private[api] object ExpandAnswer:

  private val Action = "expandtemplates"

  /** For how many seconds an answer that tells the time may be kept: the shortest that MediaWiki
    * gives for any word of the time.
    */
  private val ShortestLife = 60L

/** What a page sets for itself, as MediaWiki keeps it. */
private[api] object PageProperties:

  def of(displayTitle: Option[String], defaultSort: Option[String]): Vector[(String, String)] =
    displayTitle.map("displaytitle" -> _).toVector ++ defaultSort.map("defaultsort" -> _)

/** What a browser is to load with a page. */
private[api] object Loaded:

  def modules(scripts: Vector[String], styles: Vector[String]): Vector[(String, Told)] =
    Vector(
      "modules" -> Told.texts(scripts),
      "modulescripts" -> Told.texts(Vector.empty),
      "modulestyles" -> Told.texts(styles)
    )

  /** No page here gives a script any variables. New at each call, since an answer may be changed by
    * who gets it.
    */
  def variables: (String, Told) = "jsconfigvars" -> Told.Plain(ujson.Obj())
  val encodedVariables: (String, Told) = "encodedjsconfigvars" -> Told.text("[]")
