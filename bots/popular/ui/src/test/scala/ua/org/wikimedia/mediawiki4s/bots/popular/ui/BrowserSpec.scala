package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.io.IOException
import java.net.URI

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.prop.TableDrivenPropertyChecks

class BrowserSpec extends AnyFlatSpec with Matchers with TableDrivenPropertyChecks:

  private val address = URI.create("http://127.0.0.1:8080/0123/?a=1&b=2")

  "command" should "be the system's own opener, never a shell" in {
    val systems = Table(
      ("os.name", "command"),
      ("Linux", Vector("xdg-open")),
      ("Mac OS X", Vector("open")),
      ("Windows 11", Vector("rundll32", "url.dll,FileProtocolHandler")),
      ("FreeBSD", Vector("xdg-open"))
    )
    forAll(systems) { (name, opener) =>
      Browser.command(name, Set("DISPLAY"), address) shouldBe Some(opener :+ address.toString)
    }
  }

  it should "be none on a system whose terminal has no display" in {
    Browser.command("Linux", Set("PATH"), address) shouldBe None
    Browser.command("Linux", Set("WAYLAND_DISPLAY"), address) should not be None
    Browser.command("Mac OS X", Set.empty, address) should not be None
    Browser.command("Windows 11", Set.empty, address) should not be None
  }

  "open" should "tell a browser that cannot be opened in one line" in {
    val lines = Vector.newBuilder[String]
    Browser.open(_ => throw IOException("no such file"), line => (lines += line): Unit)(address)
    lines.result() shouldBe
      Vector("the browser could not be opened (IOException): open the address")
  }
