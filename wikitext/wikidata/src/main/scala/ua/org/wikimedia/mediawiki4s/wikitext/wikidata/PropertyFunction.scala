package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import ua.org.wikimedia.mediawiki4s.id.EntityId
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ExtensionCall, ScriptPage}

<<<<<<< HEAD
import ValueText.Form

/** `{{#property:P31}}`, `{{#property:P31|from=Q42}}` and the same with links, `{{#statements:}}`
  * (`Runner.php`, `LanguageAwareRenderer.php`).
=======
/** `{{#property:P31}}` and `{{#property:P31|from=Q42}}` (`Runner.php`,
  * `LanguageAwareRenderer.php`).
>>>>>>> origin/main
  */
private[wikidata] final class PropertyFunction(
    page: ScriptPage,
    reads: EntityReads,
    settings: WikidataSettings
):
  import PropertyFunction.*

<<<<<<< HEAD
  private val statements = StatementText(reads, ValueText(page, reads, settings.hasMaps, identity))

  def written(call: ExtensionCall, form: Form): String =
    entityOf(call).fold("")(written(_, call.first, form))

  private def written(id: EntityId, name: String, form: Form): String =
    try
      statements
        .written(id, name, None, form)(throw TooMany)
=======
  private val statements = StatementText(reads, ValueText(page, reads))

  def plain(call: ExtensionCall): String =
    entityOf(call).fold("")(plain(_, call.first))

  private def plain(id: EntityId, name: String): String =
    try
      statements
        .plain(id, name, None)(throw TooMany)
>>>>>>> origin/main
        .getOrElse(failed(name, page.notice("wikibase-property-notfound", name)))
    catch
      case TooMany =>
        val most = settings.entitiesOfPage
        failed(name, s"Too many entities loaded, must not load more than $most entities.")

  /** The entity that the call names, whose first reading costs much, else that of the page. */
  private def entityOf(call: ExtensionCall): Option[EntityId] =
    call.argument("from").filterNot(isNone) match
      case Some(id) =>
        EntityId.parse(id).filter(id => reads.kept.isOpened(id) || page.expensive())
      case None => reads.kept.itemOf(page.titles.pageTitle(page.title))

  private def failed(name: String, why: String): String =
    val message = page.notice("wikibase-property-render-error", name, why)
    s"""<p class="error wikibase-error">$message</p>"""

private object PropertyFunction:

  /** What PHP takes for nothing. */
  private def isNone(text: String): Boolean = text.isEmpty || text == "0"

  private object TooMany extends RuntimeException("", None.orNull, false, false)
