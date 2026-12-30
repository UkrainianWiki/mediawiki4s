package ua.org.wikimedia.mediawiki4s.wikimedia

import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.modules.GeneratedSetBehaviours
import ua.org.wikimedia.mediawiki4s.wikimedia.generated.*
import ua.org.wikimedia.mediawiki4s.user.UserName

/** Every generated class of the Wikimedia set, checked against `snapshots/wikimedia/`: the cases
  * every set shares (`GeneratedSetBehaviours`), and those that name a Wikimedia module.
  */
class WikimediaGeneratedSpec
    extends GeneratedSetBehaviours(
      "wikimedia",
      WikimediaRegistry,
      WikimediaRegistryExamples.all,
      WikimediaGeneratedSpec.WriteActions
    ):

  "the Wikimedia request sides" should "send prefixed names and string families" in {
    GlobalUserInfoParams()
      .user(UserName("ExampleUser"))
      .prop(GlobalUserInfoParams.Prop.Merged, GlobalUserInfoParams.Prop.Editcount)
      .toParams shouldBe
      Vector("guiuser" -> Single("ExampleUser"), "guiprop" -> Multi(Seq("merged", "editcount")))
    GlobalUsageParams().site("enwiki").toParams shouldBe Vector("gusite" -> Multi(Seq("enwiki")))
  }

  it should "know generators and token types" in {
    GeoSearchParams().coord("50.45|30.52").radius(1000L).toGeneratorParams shouldBe Vector(
      "generator" -> Single("geosearch"),
      "ggscoord" -> Single("50.45|30.52"),
      "ggsradius" -> Single("1000")
    )
    GlobalUserRightsParams().toRequest.token shouldBe Some("userrights")
  }

object WikimediaGeneratedSpec:

  /** The actions of `snapshots/wikimedia/` whose request is a write, with their token types, read
    * from the snapshot (`writerights`, and the `tokentype` of the parameter `token`); a snapshot
    * refresh must edit this list in a reviewed commit. CentralAuth names its own token types for
    * two of them. AbuseFilter's `abuselogprivatedetails` is a write although it changes nothing a
    * reader sees: the wiki logs every access to an entry's private details.
    */
  val WriteActions: Map[String, Option[String]] = Map(
    "abusefilterunblockautopromote" -> Some("csrf"),
    "abuselogprivatedetails" -> Some("csrf"),
    "createlocalaccount" -> Some("csrf"),
    "deleteglobalaccount" -> Some("deleteglobalaccount"),
    "globaluserrights" -> Some("userrights"),
    "setglobalaccountstatus" -> Some("setglobalaccountstatus")
  )
