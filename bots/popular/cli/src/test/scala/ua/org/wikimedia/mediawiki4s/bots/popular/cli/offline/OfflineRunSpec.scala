package ua.org.wikimedia.mediawiki4s.bots.popular.cli.offline

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.TestFonts

/** The bot as a process of its own, from the test's classes, against the stand-in for the sites:
  * the runs `NativeCheck` compares the native executable with.
  */
class OfflineRunSpec extends AnyFlatSpec with Matchers:

  "The bot" should "go through its whole runs without the network" in {
    val fonts = TestFonts.require()
    Folders.temporary { folder =>
      OfflineProxy.using(OfflineSites(fonts), folder) { proxy =>
        val classes = Program.classes(System.getProperty("java.class.path"))
        val outputs = Scenarios.run(classes, proxy, folder)
        withClue(proxy.unanswered.mkString("unanswered:\n", "\n", "\n")) {
          outputs.problems shouldBe empty
        }
        proxy.unanswered shouldBe empty
        outputs.files.keySet should contain allOf (
          "help/help.txt",
          "count/list.txt",
          "count/review.tsv",
          "reviewed/list.wiki",
          "ui/review.tsv",
          "ui/list.txt"
        )
        for folder <- Vector("count/cards", "ui/cards") do
          outputs.files.keySet.count(name =>
            name.startsWith(folder) && name.endsWith(".svg")
          ) shouldBe 4
      }
    }
  }

  "The check" should "name each file that differs or that one program alone wrote" in {
    val jar = Map("a" -> Array[Byte](1), "b" -> Array[Byte](2), "c" -> Array[Byte](3))
    val native = Map("a" -> Array[Byte](1), "b" -> Array[Byte](9), "d" -> Array[Byte](4))
    NativeCheck.differences(jar, jar) shouldBe empty
    NativeCheck.differences(jar, native) shouldBe
      Vector("b differs", "c is the jar's alone", "d is the executable's alone")
  }

  "The proxy" should "refuse and keep an address it has no answer for" in {
    Folders.temporary { folder =>
      OfflineProxy.using(OfflineSites(Map.empty), folder) { proxy =>
        proxy.sites
          .answer(Asked("GET", "example.org", "/nothing", Map.empty, Map.empty))
          .status shouldBe
          OfflineSites.Unanswered
        proxy.unanswered shouldBe Vector("GET example.org/nothing")
      }
    }
  }
