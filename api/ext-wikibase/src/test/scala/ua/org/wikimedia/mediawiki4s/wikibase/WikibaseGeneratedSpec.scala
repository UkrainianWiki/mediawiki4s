package ua.org.wikimedia.mediawiki4s.wikibase

import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.modules.GeneratedSetBehaviours
import ua.org.wikimedia.mediawiki4s.wikibase.generated.*

/** Every generated class of the Wikibase set, checked against `snapshots/wikibase/`: the cases
  * every set shares (`GeneratedSetBehaviours`), and those that name a Wikibase module.
  */
class WikibaseGeneratedSpec
    extends GeneratedSetBehaviours(
      "wikibase",
      WikibaseRegistry,
      WikibaseRegistryExamples.all,
      WikibaseGeneratedSpec.WriteActions
    ):

  "the Wikibase request sides" should "take free-text families as strings" in {
    WbSearchEntitiesParams("example", "en").toParams shouldBe
      Vector("search" -> Single("example"), "language" -> Single("en"))
    WbGetEntitiesParams()
      .ids("Q101", "Q102")
      .props(WbGetEntitiesParams.Props.Labels)
      .languages("en", "uk")
      .toParams shouldBe Vector(
      "ids" -> Multi(Seq("Q101", "Q102")),
      "props" -> Multi(Seq("labels")),
      "languages" -> Multi(Seq("en", "uk"))
    )
  }

  it should "derive a token write and escape a keyword" in {
    val r = WbEditEntityParams("{}").`new`("item").toRequest
    (r.action, r.post, r.write, r.token) shouldBe ("wbeditentity", true, true, Some("csrf"))
    r.params shouldBe Vector("data" -> Single("{}"), "new" -> Single("item"))
  }

object WikibaseGeneratedSpec:

  /** The actions of `snapshots/wikibase/` whose request is a write, with their token types, read
    * from the snapshot (`writerights`, and the `tokentype` of the parameter `token`); a snapshot
    * refresh must edit this list in a reviewed commit. The internal actions of WikibaseLexeme
    * (`wbladdform`, `wbleditformelements`, ...) have no generated class and are not listed.
    */
  val WriteActions: Map[String, Option[String]] = Map(
    "wbcreateclaim" -> Some("csrf"),
    "wbcreateredirect" -> Some("csrf"),
    "wbeditentity" -> Some("csrf"),
    "wblinktitles" -> Some("csrf"),
    "wblmergelexemes" -> Some("csrf"),
    "wbmergeitems" -> Some("csrf"),
    "wbremoveclaims" -> Some("csrf"),
    "wbremovequalifiers" -> Some("csrf"),
    "wbremovereferences" -> Some("csrf"),
    "wbsetaliases" -> Some("csrf"),
    "wbsetclaim" -> Some("csrf"),
    "wbsetclaimvalue" -> Some("csrf"),
    "wbsetdescription" -> Some("csrf"),
    "wbsetlabel" -> Some("csrf"),
    "wbsetqualifier" -> Some("csrf"),
    "wbsetreference" -> Some("csrf"),
    "wbsetsitelink" -> Some("csrf")
  )
