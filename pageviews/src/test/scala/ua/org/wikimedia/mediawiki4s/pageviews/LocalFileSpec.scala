package ua.org.wikimedia.mediawiki4s.pageviews

import java.nio.channels.ClosedByInterruptException
import java.nio.file.attribute.{FileTime, PosixFilePermissions}
import java.nio.file.{AccessDeniedException, FileSystemException, FileSystems, Files, Path}
import java.time.Instant

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class LocalFileSpec extends AnyFlatSpec with Matchers:
  import DumpBytes.{put, replace, temporary}

  private val Name = "2026/2026-01/pageviews-20260102-user.bz2"
  private val Bytes = Array.tabulate[Byte](10)(_.toByte)

  private def changed(root: Path, version: String): Unit =
    LocalFile(root, Name).version should not be version

  "LocalFile" should "give the bytes of a range, and at the end of the file what is left" in
    temporary { root =>
      put(root, Name, Bytes)
      val file = LocalFile(root, Name)
      file.path shouldBe Name
      file.size shouldBe 10
      file.read(2, 4) shouldBe Array[Byte](2, 3, 4, 5)
      file.read(0, 10) shouldBe Bytes
      file.read(7, 100) shouldBe Array[Byte](7, 8, 9)
      file.read(10, 4) shouldBe empty
    }

  it should "have a version of its size, its inode and the time of its change in full" in
    temporary { root =>
      val place = put(root, Name, Bytes)
      val time = Instant.parse("2026-01-03T04:05:06.123456Z")
      Files.setLastModifiedTime(place, FileTime.from(time))
      assume(place.getFileSystem.supportedFileAttributeViews.contains("unix"), "no inodes here")
      val inode = Files.getAttribute(place, "unix:ino")
      val version = LocalFile(root, Name).version
      // The text is kept with the slices: another one would have every file counted anew.
      version shouldBe s"size=10 modified=2026-01-03T04:05:06.123456Z inode=$inode"
      LocalFile(root, Name).version shouldBe version
      Files.setLastModifiedTime(place, FileTime.from(time.plusNanos(1000)))
      changed(root, version)
      Files.setLastModifiedTime(place, FileTime.from(time))
      LocalFile(root, Name).version shouldBe version
      replace(place, Bytes)
      changed(root, version)
    }

  it should "go by the size and the time where the file system has no inodes" in temporary { root =>
    val archive = root.resolve("dumps.zip")
    val time = FileTime.from(Instant.parse("2026-01-03T04:05:06Z"))
    Using.resource(FileSystems.newFileSystem(archive, Map("create" -> "true").asJava)) { files =>
      val inside = files.getPath("/dumps")
      Files.setLastModifiedTime(put(inside, Name, Bytes), time)
      val file = LocalFile(inside, Name)
      file.version shouldBe "size=10 modified=2026-01-03T04:05:06Z"
      file.read(2, 4) shouldBe Array[Byte](2, 3, 4, 5)
    }
  }

  it should "refuse to read on from a file that was changed or replaced" in temporary { root =>
    val place = put(root, Name, Bytes)
    val changes = Vector[() => Unit](
      () => Files.write(place, Bytes :+ 1.toByte): Unit,
      () => Files.write(place, Bytes.take(5)): Unit,
      () => Files.setLastModifiedTime(place, FileTime.fromMillis(1)): Unit,
      () => replace(place, Bytes)
    )
    for change <- changes do
      val file = LocalFile(root, Name)
      file.read(0, 1) shouldBe Array[Byte](0)
      change()
      the[PageviewsError.Replaced] thrownBy file.read(0, 4) shouldBe PageviewsError.Replaced(Name)
  }

  it should "tell a file taken away while it is read as missing" in temporary { root =>
    val place = put(root, Name, Bytes)
    val file = LocalFile(root, Name)
    Files.delete(place)
    the[PageviewsError.NoFile] thrownBy file.read(0, 4) shouldBe
      PageviewsError.NoFile(place.toString)
  }

  it should "tell what is missing by its full path" in temporary { root =>
    def missing(root: Path) = (the[PageviewsError.NoFile] thrownBy LocalFile(root, Name)).path
    val absent = root.resolve("absent")
    missing(absent) shouldBe absent.toString
    val folder = root.resolve("other").resolve("pageview_complete")
    missing(root) shouldBe folder.toString
    val place = folder.resolve(Name)
    Files.createDirectories(place)
    withClue("a folder in the file's place: ")(missing(root) shouldBe place.toString)
    Files.delete(place)
    missing(root) shouldBe place.toString
    val notAFolder = Files.write(root.resolve("file"), Bytes)
    missing(notAFolder) shouldBe notAFolder.toString
  }

  it should "fail on what may not be read, naming it" in temporary { root =>
    val place = put(root, Name, Bytes)
    for (closed, open) <- Vector(place -> "rw-------", place.getParent -> "rwx------") do
      Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("---------"))
      try
        assume(!Files.isReadable(closed), "this account reads anything")
        val refused = the[AccessDeniedException] thrownBy LocalFile(root, Name).read(0, 4)
        refused.getMessage should include(place.toString)
      finally Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString(open)): Unit
  }

  it should "name the file of a read that fails, with the reason" in temporary { root =>
    // A folder opens as a file does on Linux, and only its read fails, without a path.
    val folder = Files.createDirectory(root.resolve("folder"))
    val failed = the[FileSystemException] thrownBy LocalFile.bytesOf(folder, 0, 4)
    failed.getFile shouldBe folder.toString
    assume(Option(failed.getReason).isDefined, "a folder does not open as a file here")
    failed.getMessage shouldBe s"$folder: ${failed.getCause.getMessage}"
  }

  it should "let an interrupt of a read through" in temporary { root =>
    val file = Files.write(root.resolve("file"), Bytes)
    Thread.currentThread.interrupt()
    try a[ClosedByInterruptException] should be thrownBy LocalFile.bytesOf(file, 0, 4)
    finally Thread.interrupted(): Unit
  }
