package ua.org.wikimedia.mediawiki4s.cache

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class KeptFileSpec extends AnyFlatSpec with Matchers:

  "A file that is not there" should "be none, also while the thread is interrupted" in {
    TemporaryFolder.use { folder =>
      val absent = folder.resolve("absent")
      KeptFile.read(absent)(_.read()) shouldBe None
      Thread.currentThread.interrupt()
      try
        noException should be thrownBy (KeptFile.read(absent)(_.read()) shouldBe None)
        Thread.currentThread.isInterrupted shouldBe true
      finally Thread.interrupted(): Unit
    }
  }
