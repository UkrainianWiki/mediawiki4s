package ua.org.wikimedia.mediawiki4s.bots.metrics

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary

class KeptFileSpec extends AnyFlatSpec with Matchers:

  "A file that is not there" should "be none, also while the thread is interrupted" in temporary {
    folder =>
      val absent = folder.resolve("absent")
      KeptFile.read(absent)(_.read()) shouldBe None
      Thread.currentThread.interrupt()
      try
        noException should be thrownBy (KeptFile.read(absent)(_.read()) shouldBe None)
        Thread.currentThread.isInterrupted shouldBe true
      finally Thread.interrupted(): Unit
  }
