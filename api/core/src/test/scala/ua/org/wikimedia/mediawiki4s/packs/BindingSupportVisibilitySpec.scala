package ua.org.wikimedia.mediawiki4s.packs

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors

/** The extension packs bind their modules in packages of their own under `mediawiki4s`, as this
  * spec's package is, with the helpers of the core bindings. The spec pins both sides: what a pack
  * can use, and what stays hidden even from it.
  */
class BindingSupportVisibilitySpec extends AnyFlatSpec with Matchers:

  "BindingSupport" should "be visible to a package of the library outside modules" in {
    typeCheckErrors(
      """ua.org.wikimedia.mediawiki4s.modules.BindingSupport.sized(
        |  ua.org.wikimedia.mediawiki4s.modules.LinksParams.meta,
        |  Vector.empty
        |)""".stripMargin
    ) shouldBe empty
  }

  it should "offer a pack every helper it builds a binding from" in {
    typeCheckErrors(
      """import ua.org.wikimedia.mediawiki4s.modules.{BindingSupport, LinksParams}
        |val meta = LinksParams.meta
        |BindingSupport.parameter(meta, "limit")
        |BindingSupport.wireName(meta, "limit")
        |BindingSupport.hasLimit(meta, Vector.empty)
        |BindingSupport.propGenerator(meta, Vector.empty)
        |BindingSupport.propForm(meta, Vector.empty)
        |BindingSupport.readRows[Int](ujson.Obj(), "links")
        |BindingSupport.objectOf(ujson.Obj(), "links")
        |BindingSupport.optionalText("label", ua.org.wikimedia.mediawiki4s.query.Gate.Always, "key")
        |BindingSupport.selectedGenerator(
        |  meta,
        |  ua.org.wikimedia.mediawiki4s.query.Fields.empty,
        |  Vector.empty
        |)""".stripMargin
    ) shouldBe empty
  }

  it should "keep its private helper hidden from a pack" in {
    typeCheckErrors(
      "ua.org.wikimedia.mediawiki4s.modules.BindingSupport.show(ujson.Null)"
    ) should not be empty
  }
