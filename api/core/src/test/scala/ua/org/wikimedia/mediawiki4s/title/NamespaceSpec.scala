package ua.org.wikimedia.mediawiki4s.title

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import scala.compiletime.testing.typeCheckErrors

class NamespaceSpec extends AnyFlatSpec with Matchers:

  "Namespace" should "hold its number" in {
    Namespace(100).value shouldBe 100
  }

  it should "name the core namespaces by their numbers" in {
    Namespace.Main.value shouldBe 0
    Namespace.File.value shouldBe 6
    Namespace.Special.value shouldBe -1
    Namespace.Media.value shouldBe -2
    Namespace.CategoryTalk.value shouldBe 15
  }

  it should "read and write the number" in {
    upickle.default.read[Namespace]("-1") shouldBe Namespace.Special
    upickle.default.write(Namespace(100)) shouldBe "100"
  }

  it should "sort as its number" in {
    Vector(Namespace(14), Namespace.Main, Namespace(-2)).sorted shouldBe
      Vector(Namespace.Media, Namespace.Main, Namespace.Category)
  }

  it should "match by its number in a pattern" in {
    val number = Namespace(100) match
      case Namespace(n) => n
    number shouldBe 100
  }

  it should "keep the canonical names of the core namespaces but the main one" in {
    Namespace.CanonicalNames(Namespace.UserTalk) shouldBe "User talk"
    Namespace.CanonicalNames(Namespace.File) shouldBe "File"
    Namespace.CanonicalNames.contains(Namespace.Main) shouldBe false
  }

  it should "not be taken for an Int, nor for an id" in {
    typeCheckErrors("val n: Int = Namespace.File") should not be empty
    typeCheckErrors("val ns: Namespace = 6") should not be empty
    typeCheckErrors("Title(6, \"x\")") should not be empty
  }

  it should "compare with a namespace only" in {
    typeCheckErrors("Namespace.File == Namespace(6)") shouldBe empty
    typeCheckErrors("Namespace.File == 6") should not be empty
    typeCheckErrors(
      "Namespace.File == ua.org.wikimedia.mediawiki4s.id.PageId(6)"
    ) should not be empty
  }
