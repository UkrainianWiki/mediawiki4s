package ua.org.wikimedia.mediawiki4s.dumps.history

import java.nio.file.{Files, Path}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary

class HistoryStoreSpec extends AnyFlatSpec with Matchers:
  import HistorySite.{November, October, place, placeOf, put}

  private val Name = PartName(November, "xxwiki", PartSpan.OfYear(2025))
  private val NewYear = Name.copy(span = PartSpan.OfYear(2026))
  private val Source = PartName(November, "xxwikisource", PartSpan.AllTime)

  private def bytes(count: Int): Array[Byte] = Array.fill(count)(1)

  private def filled(root: Path): HistoryStore =
    put(root, NewYear, bytes(4))
    put(root, Name, bytes(3))
    put(root, Source, bytes(5))
    put(root, Name.copy(version = October), bytes(6))
    val wiki = placeOf(root, "2026-11", "xxwiki")
    for name <- Seq(
        "2026-11.xxwiki.2023.tsv.bz2.part",
        ".mediawiki4s-101.part",
        "notes.txt",
        // Of another version and of another wiki: not where they belong.
        "2026-10.xxwiki.2022.tsv.bz2",
        "2026-11.xxwikisource.2022.tsv.bz2"
      )
    do Files.write(wiki.resolve(name), bytes(1))
    // A folder is no file, whatever its name.
    Files.createDirectory(place(root, Name.copy(span = PartSpan.OfYear(2024))))
    HistoryStore(root)

  "HistoryStore" should "list the versions and the files that lie under its root" in
    temporary { root =>
      val store = filled(root)
      store.versions shouldBe Vector(November, October)
      store.parts(November, "xx.wikipedia") shouldBe
        Vector(PartFile(Name, Some(3)), PartFile(NewYear, Some(4)))
      store.parts(November, "xx.wikisource") shouldBe Vector(PartFile(Source, Some(5)))
      store.parts(October, "xx.wikisource") shouldBe empty
      withClue("a wiki mistyped so that it names no folder: ") {
        store.parts(November, "xx/wikipedia") shouldBe empty
      }
    }

  it should "have no version that has no file yet" in temporary { root =>
    val store = filled(root)
    val history = placeOf(root, "2026-09", "xxwiki")
    Files.createDirectories(history)
    Files.write(history.resolve(".mediawiki4s-101.part"), bytes(1))
    Files.write(history.getParent.resolveSibling("2026-08"), bytes(1))
    Files.write(history.getParent.resolveSibling("readme.html"), bytes(1))
    store.versions shouldBe Vector(November, October)
  }

  it should "open a file, and tell one that is not there by its path" in temporary { root =>
    val store = filled(root)
    store.has(Name) shouldBe true
    val part = store.file(Name)
    part.name shouldBe Name
    part.path shouldBe place(root, Name)
    val absent = Name.copy(span = PartSpan.OfYear(2024))
    store.has(absent) shouldBe false
    the[DumpError.NoFile] thrownBy store.file(absent) shouldBe
      DumpError.NoFile(place(root, absent).toString)
  }

  it should "have the file of a part only with the size that the part gives" in temporary { root =>
    val store = filled(root)
    store.has(PartFile(Name, None)) shouldBe true
    store.has(PartFile(Name, Some(3))) shouldBe true
    store.has(PartFile(Name, Some(4))) shouldBe false
    store.has(PartFile(Name.copy(span = PartSpan.OfYear(2024)), None)) shouldBe false
  }

  it should "not open a file outside its root" in temporary { root =>
    val inside = root.resolve("deep").resolve("inside")
    val store = filled(inside)
    // A file that this name would lead to, were it only joined to the folder's path.
    val leading = "../../../../xxwiki"
    Files.createDirectories(root.resolve("deep/xxwiki/2026-11..."))
    Files.write(root.resolve("xxwiki.2025.tsv.bz2"), bytes(1))
    Files.isRegularFile(place(inside, Name.copy(database = leading))) shouldBe true
    for database <- Vector(leading, "/../../xxwiki", "../xxwiki", "..", "") do
      val outside = Name.copy(database = database)
      withClue(s"[$database] ") {
        store.has(outside) shouldBe false
        a[DumpError.NoFile] should be thrownBy store.file(outside)
      }
  }

  it should "be empty without its folder, or with a file in its place, and make none" in
    temporary { root =>
      val absent = root.resolve("absent")
      val file = Files.write(root.resolve("file"), bytes(1))
      for folder <- Vector(absent, file) do
        val store = HistoryStore(folder)
        store.versions shouldBe empty
        store.parts(November, "xx.wikipedia") shouldBe empty
        store.has(Name) shouldBe false
      Files.exists(absent) shouldBe false
    }
