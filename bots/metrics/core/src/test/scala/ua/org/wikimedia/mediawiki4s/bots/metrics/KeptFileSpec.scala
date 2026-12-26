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

  "A write" should "be whole or not made at all when an interrupt comes in its middle" in
    temporary { folder =>
      val file = folder.resolve("kept")
      try
        KeptFile.write(file) { out =>
          out.write(1)
          Thread.currentThread.interrupt()
          out.write(2)
        }
        Thread.currentThread.isInterrupted shouldBe true
      finally Thread.interrupted(): Unit
      def bytes = KeptFile.read(file)(_.readAllBytes.toVector)
      bytes shouldBe Some(Vector[Byte](1, 2))
      an[InterruptedException] should be thrownBy KeptFile.write(file) { out =>
        out.write(3)
        throw InterruptedException()
      }
      bytes shouldBe Some(Vector[Byte](1, 2))
      folder.toFile.list().toVector shouldBe Vector("kept")
    }
