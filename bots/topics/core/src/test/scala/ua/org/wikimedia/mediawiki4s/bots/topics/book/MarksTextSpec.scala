package ua.org.wikimedia.mediawiki4s.bots.topics.book

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.title.CategoryName

class MarksTextSpec extends AnyFlatSpec with Matchers:

  private val wiki = WikiFile("en.example", "Category", CategoryName("Root"), Vector.empty, None)
  private val text =
    "# locks\nlock\tTime\tvague\n\n# links\nlink\tstop\tCategory:Physics\tOptics\ta slide\n"
  private val optics =
    Mark.Link(Direction.Stop, CategoryName("Physics"), CategoryName("Optics"), "a slide")
  private val sound =
    Mark.Link(Direction.Follow, CategoryName("Physics"), CategoryName("Sound"), "belongs")

  "A mark" should "be added as the last line, the others left as they are" in {
    MarksText.withMark(text, sound, wiki) shouldBe
      text + "link\tfollow\tCategory:Physics\tCategory:Sound\tbelongs\n"
    MarksText.withMark(text.stripSuffix("\n"), sound, wiki) shouldBe
      text + "link\tfollow\tCategory:Physics\tCategory:Sound\tbelongs\n"
    MarksText.withMark("", sound, wiki) shouldBe sound.line + "\n"
  }

  it should "be written with the wiki's own prefix" in {
    val own = wiki.copy(prefix = "Категорія")
    MarksText.withMark("", sound, own) shouldBe
      "link\tfollow\tКатегорія:Physics\tКатегорія:Sound\tbelongs\n"
  }

  it should "take the place of the line that speaks of the same" in {
    val turned =
      Mark.Link(Direction.Follow, CategoryName("Physics"), CategoryName("Optics"), "it belongs")
    MarksText.withMark(text, turned, wiki) shouldBe
      text.replace("link\tstop\tCategory:Physics\tOptics\ta slide", turned.line)
  }

  it should "take the place of a link to discuss, and be replaced by one" in {
    val asked = Mark.Discuss(CategoryName("Physics"), CategoryName("Optics"), "is it physics?")
    val asking = MarksText.withMark(text, asked, wiki)
    asking shouldBe text.replace("link\tstop\tCategory:Physics\tOptics\ta slide", asked.line)
    asked.line shouldBe "link\tdiscuss\tCategory:Physics\tCategory:Optics\tis it physics?"
    MarksText.withMark(asking, optics, wiki) should include(optics.line)
  }

  it should "change nothing when it is there" in {
    MarksText.withMark(text, optics, wiki) shouldBe text
  }

  it should "be taken out with its line alone" in {
    MarksText.without(text, optics, wiki) shouldBe "# locks\nlock\tTime\tvague\n\n# links\n"
    MarksText.without(text, sound, wiki) shouldBe text
  }

  "A file with a byte-order mark and CRs" should "keep them" in {
    val windows = "\uFEFFlock\tTime\tvague\r\nlock\tSpace\tvague\r\n"
    MarksText.without(windows, Mark.Lock(CategoryName("Space"), "vague"), wiki) shouldBe
      "\uFEFFlock\tTime\tvague\r\n"
    MarksText.without(windows, Mark.Lock(CategoryName("Time"), "vague"), wiki) shouldBe
      "\uFEFFlock\tSpace\tvague\r\n"
    MarksText.withMark(windows, Mark.Lock(CategoryName("Time"), "too vague"), wiki) shouldBe
      "\uFEFFlock\tCategory:Time\ttoo vague\r\nlock\tSpace\tvague\r\n"
  }

  it should "keep a CR inside a line, which ends no line" in {
    val split = "lock\tTime\tva\rgue\n# lock\rlock\tSpace\tvague\n"
    val time = Mark.Lock(CategoryName("Time"), "vague")
    MarksText.without(split, time, wiki) shouldBe "# lock\rlock\tSpace\tvague\n"
    MarksText.withMark(split, time, wiki) shouldBe split
    MarksText.without(split, Mark.Lock(CategoryName("Space"), "vague"), wiki) shouldBe split
  }
