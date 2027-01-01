package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption.{CREATE, WRITE}

import scala.concurrent.duration.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary

class RulebookLockSpec extends AnyFlatSpec with Matchers:

  "The lock of a rulebook" should "be held while something runs, and given back" in temporary {
    folder =>
      RulebookLock.holding(folder, Duration.Zero) {
        val second = the[NotWritten] thrownBy
          RulebookLock.holding(folder, Duration.Zero)(fail("two have the lock"))
        second.getMessage should startWith("nothing is written: ")
        "first"
      } shouldBe "first"
      an[IllegalStateException] should be thrownBy
        RulebookLock.holding(folder, Duration.Zero)(throw IllegalStateException("failed"))
      RulebookLock.holding(folder, Duration.Zero)("again") shouldBe "again"
  }

  it should "not be taken for held because its file is there" in temporary { folder =>
    Files.writeString(folder.resolve(RulebookLock.Name), "left by a process that was killed")
    RulebookLock.holding(folder, Duration.Zero)("done") shouldBe "done"
  }

  it should "be the system's own lock on the file" in temporary { folder =>
    val file = folder.resolve(RulebookLock.Name)
    Using.resource(FileChannel.open(file, CREATE, WRITE)) { channel =>
      val lock = channel.lock()
      a[NotWritten] should be thrownBy RulebookLock.holding(folder, Duration.Zero)(())
      lock.release()
      RulebookLock.holding(folder, Duration.Zero)("done") shouldBe "done"
    }
  }
