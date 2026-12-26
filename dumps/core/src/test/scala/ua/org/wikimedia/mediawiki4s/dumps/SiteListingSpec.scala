package ua.org.wikimedia.mediawiki4s.dumps

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.SiteListing.Listed

class SiteListingSpec extends AnyFlatSpec with Matchers:

  /** As the site writes it: a long name is cut in the text of its link, never in the address. */
  private val Listing = Vector(
    """<h1>Index of /other/example/</h1><hr><pre><a href="../">../</a>""",
    """<a href="2026-12-01/">2026-12-01/</a>             08-Dec-2026 03:05                   -""",
    """<a href="SUMS">SUMS</a>                    08-Dec-2026 03:05                 106""",
    """<a href="a-long-name.xml.bz2">a-long-..&gt;</a> 08-Dec-2026 03:05          1304017777""",
    """<a href="unsized">unsized</a>""",
    "</pre><hr></body>"
  )

  "SiteListing" should "give the folders and the files with their sizes, whatever ends the lines" in {
    for end <- Vector("\n", "\r\n") do
      val text = Listing.mkString(end)
      SiteListing.folders(text) shouldBe Vector("..", "2026-12-01")
      SiteListing.files(text) shouldBe Vector(
        Listed("SUMS", Some(106L)),
        Listed("a-long-name.xml.bz2", Some(1304017777L)),
        Listed("unsized", None)
      )
  }

  it should "give nothing of what is no listing" in {
    SiteListing.folders("<p>Example</p>") shouldBe empty
    SiteListing.files("<p>Example</p>") shouldBe empty
  }
