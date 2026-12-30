package ua.org.wikimedia.mediawiki4s.pageviews

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class DamagedBlockSpec extends AnyFlatSpec with Matchers:

  "WikiSlice" should "refuse a block that does not unpack" in {
    val file = DumpBytes.bzip2(DumpBytes.rows("xx.wiki", 20000))
    val broken = file.clone()
    broken(file.length / 2) = (broken(file.length / 2) ^ 0x10).toByte

    a[PageviewsError.Damaged] should be thrownBy
      WikiSlice(DumpBytes.InMemory(broken), "xx.wiki", 3).foreach(_ => ())
  }
