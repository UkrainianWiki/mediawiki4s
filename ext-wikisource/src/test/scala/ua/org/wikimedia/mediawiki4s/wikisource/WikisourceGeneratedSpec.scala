package ua.org.wikimedia.mediawiki4s.wikisource

import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.modules.GeneratedSetBehaviours
import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikisource.generated.*

/** Every generated class of the Wikisource set, checked against `snapshots/wikisource/`: the cases
  * every set shares (`GeneratedSetBehaviours`), and those that name a module of ProofreadPage.
  */
class WikisourceGeneratedSpec
    extends GeneratedSetBehaviours(
      "wikisource",
      WikisourceRegistry,
      WikisourceRegistryExamples.all,
      // ProofreadPage has no action, so none that writes.
      Map.empty
    ):

  import ProofreadPagesInIndexParams.Prop

  "the Wikisource request sides" should "name a work's page by its title or its id" in {
    ProofreadPagesInIndexParams()
      .title(PageTitle("Index:Example.djvu"))
      .prop(Prop.Ids, Prop.Formattedpagenumber)
      .toParams shouldBe Vector(
      "prppiititle" -> Single("Index:Example.djvu"),
      "prppiiprop" -> Multi(Seq("ids", "formattedpagenumber"))
    )
    ProofreadPagesInIndexParams().pageid(PageId(101)).toGeneratorParams shouldBe
      Vector("generator" -> Single("proofreadpagesinindex"), "gprppiipageid" -> Single("101"))
  }

  it should "leave the internal module out" in {
    WikisourceRegistry.get("query+defaultcontentforpage") shouldBe None
    WikisourceRegistry.modules should have size 4
  }
