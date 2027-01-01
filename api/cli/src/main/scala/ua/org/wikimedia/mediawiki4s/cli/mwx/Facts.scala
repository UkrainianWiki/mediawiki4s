package ua.org.wikimedia.mediawiki4s.cli.mwx

import ua.org.wikimedia.mediawiki4s.apidocs.{ApiDocs, Links, ModuleDoc}
import ua.org.wikimedia.mediawiki4s.modules.generated.ModuleRegistry
import ua.org.wikimedia.mediawiki4s.modules.{ModuleMeta, ModuleSet}
import ua.org.wikimedia.mediawiki4s.wikibase.generated.WikibaseRegistry
import ua.org.wikimedia.mediawiki4s.wikimedia.assessments.generated.AssessmentsRegistry
import ua.org.wikimedia.mediawiki4s.wikimedia.generated.WikimediaRegistry
import ua.org.wikimedia.mediawiki4s.wikisource.generated.WikisourceRegistry

/** What the tool knows of the API before it asks a wiki: the recorded docs (parameters, help) and
  * the generated modules' metadata (whether a request is posted or a write, its token type), the
  * latter made on first use, so what needs only the docs (help, the completion callback) never
  * loads the generated registries.
  */
private[mediawiki4s] final class Facts(val docs: ApiDocs, modulesOf: => ModuleSet):

  /** The generated modules' metadata, made on first use. */
  lazy val modules: ModuleSet = modulesOf

  /** The paths of the actions the docs know, in the docs' order. */
  def actions: Vector[String] = docs.modules.filter(_.group == Facts.ActionGroup).map(_.path)

  /** The docs of the action of this path; `None` for a module that is not an action. */
  def action(path: String): Option[ModuleDoc] =
    docs.module(path).filter(_.group == Facts.ActionGroup)

  /** Which answer fields of the docs feed which parameters, joined on first use. */
  lazy val links: Links = Links(docs)

  /** The wire names of the parameters any module of the docs marks sensitive, read on first use. */
  lazy val sensitiveNames: Set[String] =
    docs.modules.flatMap(_.parameters.filter(_.sensitive).map(_.wireName)).toSet

private[mediawiki4s] object Facts:

  private val ActionGroup = "action"

  /** The docs of every set and the registries of core and the packs, in that order; the registries
    * are read on the first use of `modules`.
    */
  val default: Facts = Facts(
    ApiDocs(),
    new ModuleSet:
      val modules: Vector[ModuleMeta] =
        ModuleRegistry.modules ++ WikibaseRegistry.modules ++ WikimediaRegistry.modules ++
          WikisourceRegistry.modules ++ AssessmentsRegistry.modules
  )
