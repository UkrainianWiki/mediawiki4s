package ua.org.wikimedia.mediawiki4s.id

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given
import ua.org.wikimedia.mediawiki4s.query.{Fields, ValueKind}

/** The id kinds beside the page, revision, user and log ids: a recent change's, a block's, an
  * AbuseFilter log entry's, an AbuseFilter filter's and a deleted file's.
  */
class IdKindsSpec extends AnyFlatSpec with Matchers:

  "RecentChangeId" should "hold, read, write, sort and match as its number" in {
    RecentChangeId(7).value shouldBe 7L
    upickle.default.write(RecentChangeId(7)) shouldBe "7"
    upickle.default.read[RecentChangeId]("7") shouldBe RecentChangeId(7)
    Vector(RecentChangeId(3), RecentChangeId(1)).sorted shouldBe
      Vector(RecentChangeId(1), RecentChangeId(3))
    (RecentChangeId(5) match
      case RecentChangeId(5L) => true
      case _                  => false
    ) shouldBe true
  }

  it should "not be taken for a Long nor for another id, and compare with its kind only" in {
    typeCheckErrors("val n: Long = RecentChangeId(5)") should not be empty
    typeCheckErrors("val r: RecentChangeId = 1L") should not be empty
    typeCheckErrors("val r: RecentChangeId = RevisionId(1)") should not be empty
    typeCheckErrors("RecentChangeId(1) == RecentChangeId(1)") shouldBe empty
    typeCheckErrors("RecentChangeId(1) == RevisionId(1)") should not be empty
    typeCheckErrors("RecentChangeId(1) == 1L") should not be empty
  }

  "BlockId" should "hold, read, write, sort and match as its number" in {
    BlockId(7).value shouldBe 7L
    upickle.default.write(BlockId(7)) shouldBe "7"
    upickle.default.read[BlockId]("7") shouldBe BlockId(7)
    Vector(BlockId(3), BlockId(1)).sorted shouldBe Vector(BlockId(1), BlockId(3))
    (BlockId(5) match
      case BlockId(5L) => true
      case _           => false
    ) shouldBe true
  }

  it should "not be taken for a Long nor for another id, and compare with its kind only" in {
    typeCheckErrors("val n: Long = BlockId(5)") should not be empty
    typeCheckErrors("val b: BlockId = 1L") should not be empty
    typeCheckErrors("val b: BlockId = UserId(1)") should not be empty
    typeCheckErrors("BlockId(1) == BlockId(1)") shouldBe empty
    typeCheckErrors("BlockId(1) == UserId(1)") should not be empty
    typeCheckErrors("BlockId(1) == 1L") should not be empty
  }

  "AbuseLogId" should "hold, read, write, sort and match as its number" in {
    AbuseLogId(7).value shouldBe 7L
    upickle.default.write(AbuseLogId(7)) shouldBe "7"
    upickle.default.read[AbuseLogId]("7") shouldBe AbuseLogId(7)
    Vector(AbuseLogId(3), AbuseLogId(1)).sorted shouldBe Vector(AbuseLogId(1), AbuseLogId(3))
    (AbuseLogId(5) match
      case AbuseLogId(5L) => true
      case _              => false
    ) shouldBe true
  }

  it should "not be taken for a logging id, a recent change's id or a Long" in {
    typeCheckErrors("val n: Long = AbuseLogId(5)") should not be empty
    typeCheckErrors("val a: AbuseLogId = 1L") should not be empty
    typeCheckErrors("val a: AbuseLogId = LogId(1)") should not be empty
    typeCheckErrors("val l: LogId = AbuseLogId(1)") should not be empty
    typeCheckErrors("AbuseLogId(1) == AbuseLogId(1)") shouldBe empty
    typeCheckErrors("AbuseLogId(1) == LogId(1)") should not be empty
    typeCheckErrors("AbuseLogId(1) == RecentChangeId(1)") should not be empty
    typeCheckErrors("AbuseLogId(1) == 1L") should not be empty
  }

  "AbuseFilterId" should "hold, read, write, sort and match as its number" in {
    AbuseFilterId(7).value shouldBe 7L
    upickle.default.write(AbuseFilterId(7)) shouldBe "7"
    upickle.default.read[AbuseFilterId]("7") shouldBe AbuseFilterId(7)
    Vector(AbuseFilterId(3), AbuseFilterId(1)).sorted shouldBe
      Vector(AbuseFilterId(1), AbuseFilterId(3))
    (AbuseFilterId(5) match
      case AbuseFilterId(5L) => true
      case _                 => false
    ) shouldBe true
  }

  it should "not be taken for an AbuseFilter log id or a Long" in {
    typeCheckErrors("val n: Long = AbuseFilterId(5)") should not be empty
    typeCheckErrors("val f: AbuseFilterId = 1L") should not be empty
    typeCheckErrors("val f: AbuseFilterId = AbuseLogId(1)") should not be empty
    typeCheckErrors("AbuseFilterId(1) == AbuseFilterId(1)") shouldBe empty
    typeCheckErrors("AbuseFilterId(1) == AbuseLogId(1)") should not be empty
    typeCheckErrors("AbuseFilterId(1) == 1L") should not be empty
  }

  "FileArchiveId" should "hold, read, write, sort and match as its number" in {
    FileArchiveId(7).value shouldBe 7L
    upickle.default.write(FileArchiveId(7)) shouldBe "7"
    upickle.default.read[FileArchiveId]("7") shouldBe FileArchiveId(7)
    Vector(FileArchiveId(3), FileArchiveId(1)).sorted shouldBe
      Vector(FileArchiveId(1), FileArchiveId(3))
    (FileArchiveId(5) match
      case FileArchiveId(5L) => true
      case _                 => false
    ) shouldBe true
  }

  it should "not be taken for a page id or a Long" in {
    typeCheckErrors("val n: Long = FileArchiveId(5)") should not be empty
    typeCheckErrors("val f: FileArchiveId = 1L") should not be empty
    typeCheckErrors("val f: FileArchiveId = PageId(1)") should not be empty
    typeCheckErrors("FileArchiveId(1) == FileArchiveId(1)") shouldBe empty
    typeCheckErrors("FileArchiveId(1) == PageId(1)") should not be empty
    typeCheckErrors("FileArchiveId(1) == 1L") should not be empty
  }

  "The new kinds" should "name their kind on a field and give their number to optionalId" in {
    Fields.required[RecentChangeId]("rcid").specs.head.kind shouldBe Some("RecentChangeId")
    Fields.required[BlockId]("blockid").specs.head.kind shouldBe Some("BlockId")
    Fields.required[AbuseLogId]("id").specs.head.kind shouldBe Some("AbuseLogId")
    Fields.required[AbuseFilterId]("id").specs.head.kind shouldBe Some("AbuseFilterId")
    Fields.required[FileArchiveId]("id").specs.head.kind shouldBe Some("FileArchiveId")
    Fields.optionalId[BlockId]("blockid").decode(ujson.Obj("blockid" -> 0)).blockid shouldBe None
    Fields.optionalId[BlockId]("blockid").decode(ujson.Obj("blockid" -> 4)).blockid shouldBe
      Some(BlockId(4))
    ValueKind.Names should contain allOf (
      "RecentChangeId",
      "BlockId",
      "AbuseLogId",
      "AbuseFilterId",
      "FileArchiveId"
    )
  }
