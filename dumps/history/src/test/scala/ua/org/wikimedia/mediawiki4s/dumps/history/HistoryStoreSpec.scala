package ua.org.wikimedia.mediawiki4s.dumps.history

import java.nio.file.{Files, Path}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary

class HistoryStoreSpec extends AnyFlatSpec with Matchers:
  import HistorySite.{November, October}

  private val Name = PartName(November, "xxwiki", PartSpan.OfYear(2025))

  private def filled(folder: Path): HistoryStore =
    for name <- Seq(
        "2026-11.xxwiki.2026.tsv.bz2",
        "2026-11.xxwiki.2025.tsv.bz2",
        "2026-11.xxwikisource.all-time.tsv.bz2",
        "2026-10.xxwiki.2025.tsv.bz2",
        "2026-09.xxwiki.2025.tsv.bz2.part",
        ".mediawiki4s-101.part",
        "notes.txt"
      )
    do Files.write(folder.resolve(name), Array[Byte](1, 2, 3))
    // A folder is no file, whatever its name.
    Files.createDirectory(folder.resolve("2026-11.xxwiki.2024.tsv.bz2"))
    HistoryStore(folder)

  "HistoryStore" should "list the versions and the files that lie in its folder" in
    temporary { folder =>
      val store = filled(folder)
      store.versions shouldBe Vector(November, October)
      store.parts(November, "xx.wikipedia") shouldBe
        Vector(PartFile(Name, None), PartFile(Name.copy(span = PartSpan.OfYear(2026)), None))
      store.parts(November, "xx.wikisource") shouldBe
        Vector(PartFile(PartName(November, "xxwikisource", PartSpan.AllTime), None))
      store.parts(October, "xx.wikisource") shouldBe empty
    }

  it should "open a file of its folder, and tell one that is not there" in temporary { folder =>
    val store = filled(folder)
    store.has(Name) shouldBe true
    val part = store.file(Name)
    part.name shouldBe Name
    part.path shouldBe folder.resolve(Name.fileName)
    val missing = Name.copy(span = PartSpan.OfYear(2024))
    store.has(missing) shouldBe false
    the[DumpError.NoFile] thrownBy store.file(missing) shouldBe DumpError.NoFile(missing.fileName)
  }

  it should "have the file of a part only with the size that the part gives" in temporary {
    folder =>
      val store = filled(folder)
      val size = Files.size(folder.resolve(Name.fileName))
      store.has(PartFile(Name, None)) shouldBe true
      store.has(PartFile(Name, Some(size))) shouldBe true
      store.has(PartFile(Name, Some(size + 1))) shouldBe false
      store.has(PartFile(Name.copy(span = PartSpan.OfYear(2024)), None)) shouldBe false
  }

  it should "not open a file outside its folder" in temporary { root =>
    val folder = Files.createDirectories(root.resolve("inside").resolve("2026-11."))
    Files.write(root.resolve("xxwiki.2025.tsv.bz2"), Array[Byte](1))
    val outside = Name.copy(database = "/../../xxwiki")
    val store = HistoryStore(folder.getParent)
    Files.exists(folder.getParent.resolve(outside.fileName)) shouldBe true
    store.has(outside) shouldBe false
    a[DumpError.NoFile] should be thrownBy store.file(outside)
  }

  it should "be empty without its folder, and not make it" in temporary { root =>
    val folder = root.resolve("missing")
    val store = HistoryStore(folder)
    store.versions shouldBe empty
    store.parts(November, "xx.wikipedia") shouldBe empty
    store.has(Name) shouldBe false
    Files.exists(folder) shouldBe false
  }

  "HistoryStore.defaultFolder" should "be under XDG_CACHE_HOME, else under ~/.cache" in {
    HistoryStore.defaultFolder(Map("XDG_CACHE_HOME" -> "cache")) shouldBe
      Path.of("cache", "mediawiki4s", "history")
    HistoryStore.defaultFolder(Map.empty) shouldBe
      Path.of(sys.props("user.home"), ".cache", "mediawiki4s", "history")
  }
