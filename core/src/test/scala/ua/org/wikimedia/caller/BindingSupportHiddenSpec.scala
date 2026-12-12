package ua.org.wikimedia.caller

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors

/** Code outside the library's package is a user of it: the binding helpers are not part of the
  * public API.
  */
class BindingSupportHiddenSpec extends AnyFlatSpec with Matchers:

  "BindingSupport" should "not be visible outside the library" in {
    typeCheckErrors(
      """ua.org.wikimedia.mediawiki4s.modules.BindingSupport.sized(
        |  ua.org.wikimedia.mediawiki4s.modules.LinksParams.meta,
        |  Vector.empty
        |)""".stripMargin
    ) should not be empty
  }
