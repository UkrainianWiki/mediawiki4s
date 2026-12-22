package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.lang.Short as JShort
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.US_ASCII

import scala.annotation.tailrec

/** A font's pair kerning as the JDK's shaper (HarfBuzz) applies it with kerning on: the pair
  * adjustments of the GPOS table's `kern` feature, looked up per script. FontBox reads no GPOS, and
  * the cards' fonts kern only there.
  */
final class Kerning private (byScript: Map[String, Vector[Lookup]], marks: Set[Int]):

  /** What each glyph's advance gains, in the font's units: each run of one script tag gets its
    * script's lookups, in order, each a pass over the run where the first subtable that holds a
    * pair adjusts it; no pair is kerned across a change of tag.
    */
  def deltas(glyphs: Vector[Int], tags: Vector[String]): Vector[Int] =
    Kerning
      .runs(tags)
      .foldLeft(Vector.fill(glyphs.size)(0)) { (sums, run) =>
        lookupsOf(tags(run.start)).foldLeft(sums)((done, lookup) =>
          Kerning.pass(glyphs, run, lookup, marks, done)
        )
      }

  /** The script's own lookups, else those a font gives every script, as HarfBuzz falls back. */
  private def lookupsOf(tag: String): Vector[Lookup] =
    (tag +: Kerning.FallbackScripts).iterator
      .flatMap(byScript.get)
      .nextOption()
      .getOrElse(Vector.empty)

object Kerning:

  /** No kerning: a font without a GPOS table or without a `kern` feature. */
  val Empty: Kerning = Kerning(Map.empty, Set.empty)

  private val FallbackScripts = Vector(ScriptRuns.Default, "dflt", "latn")
  private val KernFeature = "kern"
  private val TagBytes = 4

  // The GPOS header (versions 1.0 and 1.1): the offsets of its three lists.
  private val ScriptListAt = 4
  private val FeatureListAt = 6
  private val LookupListAt = 8

  // A script or feature record: a tag, then the offset of its table.
  private val RecordSize = 6
  private val RecordOffsetAt = 4
  private val CountSize = 2
  private val OffsetSize = 2

  // A LangSys table: lookup order, required feature, then the count of feature indices.
  private val LangSysCountAt = 4
  // A Feature table: its parameters, then the count of lookup indices.
  private val FeatureCountAt = 2
  // A Lookup table: type, flag, count of subtables, then their offsets.
  private val LookupFlagAt = 2
  private val IgnoreMarks = 0x8
  private val LookupCountAt = 4
  private val PairAdjustment = 2
  private val Extension = 9
  // An extension subtable: format, the type it wraps, then a 32-bit offset.
  private val ExtensionTypeAt = 2
  private val ExtensionOffsetAt = 4

  // A PairPos subtable.
  private val PairCoverageAt = 2
  private val FirstFormatAt = 4
  private val SecondFormatAt = 6
  private val GlyphPairsFormat = 1
  private val PairSetCountAt = 8
  private val PairSetsAt = 10
  private val ClassPairsFormat = 2
  private val FirstClassesAt = 8
  private val SecondClassesAt = 10
  private val FirstClassCountAt = 12
  private val SecondClassCountAt = 14
  private val ClassRecordsAt = 16

  // A value record's format bits; each set bit of the low byte is one 16-bit field.
  private val XPlacement = 0x1
  private val YPlacement = 0x2
  private val XAdvance = 0x4
  private val ValueFields = 0xff
  private val FieldSize = 2

  // Coverage and class definition tables, formats 1 (a list) and 2 (ranges).
  private val ListFormat = 1
  private val RangeFormat = 2
  private val RangesAt = 4
  private val RangeSize = 6
  private val RangeEndAt = 2
  private val RangeValueAt = 4
  private val ClassListStartAt = 2
  private val ClassListCountAt = 4
  private val ClassListValuesAt = 6

  // The GDEF header: the offset of its glyph class definition, whose class 3 is the marks.
  private val GlyphClassesAt = 4
  private val MarkClass = 3

  /** The kerning of a GPOS table's bytes, with the marks of the font's GDEF table, which a lookup
    * that ignores marks skips when it looks for a pair.
    */
  def read(gpos: Array[Byte], gdef: Option[Array[Byte]]): Kerning =
    val table = Table(ByteBuffer.wrap(gpos))
    val scripts = table.u16(ScriptListAt)
    val features = table.u16(FeatureListAt)
    val lookups = table.u16(LookupListAt)
    val kernFeatures = (0 until table.u16(features))
      .filter(index => table.tag(features + CountSize + index * RecordSize) == KernFeature)
      .toSet
    def lookupsOfFeature(index: Int): Vector[Int] =
      val feature = features + table.u16(features + CountSize + index * RecordSize + RecordOffsetAt)
      table.u16s(feature + FeatureCountAt)
    val byScript = (0 until table.u16(scripts)).flatMap { index =>
      val record = scripts + CountSize + index * RecordSize
      val script = scripts + table.u16(record + RecordOffsetAt)
      val defaultLangSys = table.u16(script)
      Option.when(defaultLangSys != 0) {
        val featureIndices = table.u16s(script + defaultLangSys + LangSysCountAt)
        table.tag(record) ->
          featureIndices.filter(kernFeatures).flatMap(lookupsOfFeature).distinct.sorted
      }
    }.toMap
    val subtables =
      byScript.values.flatten.toVector.distinct
        .map(index => index -> lookup(table, lookups, index))
        .toMap
    val marks = gdef.fold(Set.empty[Int]) { bytes =>
      val definitions = Table(ByteBuffer.wrap(bytes))
      val at = definitions.u16(GlyphClassesAt)
      if at == 0 then Set.empty
      else classes(definitions, at).collect { case (glyph, MarkClass) => glyph }.toSet
    }
    Kerning(byScript.map((tag, indices) => tag -> indices.map(subtables)), marks)

  /** The pair adjustments of one lookup; a lookup of another type has none. */
  private def lookup(table: Table, lookups: Int, index: Int): Lookup =
    val at = lookups + table.u16(lookups + CountSize + index * OffsetSize)
    val kind = table.u16(at)
    val subtables = table
      .u16s(at + LookupCountAt)
      .map(at + _)
      .flatMap { subtable =>
        if kind == Extension then
          Option.when(table.u16(subtable + ExtensionTypeAt) == PairAdjustment)(
            subtable + table.buffer.getInt(subtable + ExtensionOffsetAt)
          )
        else Option.when(kind == PairAdjustment)(subtable)
      }
      .flatMap(pairSubtable(table, _))
    Lookup((table.u16(at + LookupFlagAt) & IgnoreMarks) != 0, subtables)

  private def pairSubtable(table: Table, at: Int): Option[PairSubtable] =
    val coverage = at + table.u16(at + PairCoverageAt)
    val firstFormat = table.u16(at + FirstFormatAt)
    val secondFormat = table.u16(at + SecondFormatAt)
    val firstSize = valueSize(firstFormat)
    val pairSize = firstSize + valueSize(secondFormat)
    def pairValue(record: Int) = PairValue(
      table.xAdvance(record, firstFormat),
      table.xAdvance(record + firstSize, secondFormat),
      takesSecond = secondFormat != 0
    )
    table.u16(at) match
      case GlyphPairsFormat =>
        val firsts = coverageGlyphs(table, coverage)
        val sets = math.min(table.u16(at + PairSetCountAt), firsts.size)
        val pairs = (0 until sets).map { index =>
          val set = at + table.u16(at + PairSetsAt + index * OffsetSize)
          val seconds = Vector.tabulate(table.u16(set)) { pair =>
            val record = set + CountSize + pair * (OffsetSize + pairSize)
            table.u16(record) -> pairValue(record + OffsetSize)
          }
          // The first record of a second glyph wins, as a shaper reads them in order.
          firsts(index) -> seconds.reverse.toMap
        }
        Some(GlyphPairs(pairs.toMap))
      case ClassPairsFormat =>
        val firstCount = table.u16(at + FirstClassCountAt)
        val secondCount = table.u16(at + SecondClassCountAt)
        Some(
          ClassPairs(
            coverageGlyphs(table, coverage).toSet,
            classes(table, at + table.u16(at + FirstClassesAt)),
            classes(table, at + table.u16(at + SecondClassesAt)),
            secondCount,
            Vector.tabulate(firstCount * secondCount)(index =>
              pairValue(at + ClassRecordsAt + index * pairSize)
            )
          )
        )
      case _ => None

  private def valueSize(format: Int): Int = FieldSize * Integer.bitCount(format & ValueFields)

  /** The glyphs a coverage table lists, in the order of their coverage indices. */
  private def coverageGlyphs(table: Table, at: Int): Vector[Int] =
    table.u16(at) match
      case ListFormat  => table.u16s(at + CountSize)
      case RangeFormat =>
        Vector
          .tabulate(table.u16(at + CountSize)) { index =>
            val range = at + RangesAt + index * RangeSize
            table.u16(range) to table.u16(range + RangeEndAt)
          }
          .flatten
      case _ => Vector.empty

  /** The class of each glyph a class definition lists; a glyph it does not list is of class 0. */
  private def classes(table: Table, at: Int): Map[Int, Int] =
    table.u16(at) match
      case ListFormat =>
        val start = table.u16(at + ClassListStartAt)
        Vector
          .tabulate(table.u16(at + ClassListCountAt))(index =>
            (start + index) -> table.u16(at + ClassListValuesAt + index * OffsetSize)
          )
          .toMap
      case RangeFormat =>
        Vector
          .tabulate(table.u16(at + CountSize)) { index =>
            val range = at + RangesAt + index * RangeSize
            val value = table.u16(range + RangeValueAt)
            (table.u16(range) to table.u16(range + RangeEndAt)).map(_ -> value)
          }
          .flatten
          .toMap
      case _ => Map.empty

  /** The runs of equal tags, as index ranges. */
  private def runs(tags: Vector[String]): Vector[Range] =
    val starts = tags.indices.filter(index => index == 0 || tags(index) != tags(index - 1)).toVector
    starts.zip(starts.drop(1) :+ tags.size).map((start, end) => start until end)

  /** One lookup's pass over a run: a pair whose second glyph its record takes up is not the start
    * of the next pair, and a lookup that ignores marks pairs the glyphs on either side of them.
    */
  private def pass(
      glyphs: Vector[Int],
      run: Range,
      lookup: Lookup,
      marks: Set[Int],
      sums: Vector[Int]
  ): Vector[Int] =
    def next(index: Int): Option[Int] =
      (index until run.end).find(at => !(lookup.ignoresMarks && marks(glyphs(at))))
    @tailrec def from(first: Option[Int], done: Vector[Int]): Vector[Int] =
      first.flatMap(at => next(at + 1).map(at -> _)) match
        case None               => done
        case Some((at, second)) =>
          lookup.subtables.iterator.flatMap(_.value(glyphs(at), glyphs(second))).nextOption() match
            case Some(pair) =>
              from(
                if pair.takesSecond then next(second + 1) else Some(second),
                done
                  .updated(at, done(at) + pair.first)
                  .updated(second, done(second) + pair.second)
              )
            case None => from(Some(second), done)
    from(next(run.start), sums)

  /** The table's bytes, read big-endian as OpenType writes them. */
  private final case class Table(buffer: ByteBuffer):
    def u16(at: Int): Int = JShort.toUnsignedInt(buffer.getShort(at))
    def s16(at: Int): Int = buffer.getShort(at).toInt
    def tag(at: Int): String =
      String(Array.tabulate(TagBytes)(index => buffer.get(at + index)), US_ASCII)

    /** A count at `at`, then that many 16-bit values. */
    def u16s(at: Int): Vector[Int] =
      Vector.tabulate(u16(at))(index => u16(at + CountSize + index * OffsetSize))

    /** The XAdvance of a value record of this format, 0 when the format has none. */
    def xAdvance(record: Int, format: Int): Int =
      if (format & XAdvance) == 0 then 0
      else s16(record + FieldSize * Integer.bitCount(format & (XPlacement | YPlacement)))

/** A lookup's pair adjustments, and whether it skips marks when it looks for a pair. */
private final case class Lookup(ignoresMarks: Boolean, subtables: Vector[PairSubtable])

/** One pair adjustment, in font units: what the first and the second glyph's advances gain, and
  * whether the pair takes up the second glyph (its own value record has a format).
  */
private final case class PairValue(first: Int, second: Int, takesSecond: Boolean)

/** A PairPos subtable: the adjustment of a pair it covers. */
private sealed trait PairSubtable:
  def value(first: Int, second: Int): Option[PairValue]

/** Format 1: pairs of glyphs, listed per first glyph. */
private final case class GlyphPairs(pairs: Map[Int, Map[Int, PairValue]]) extends PairSubtable:
  def value(first: Int, second: Int): Option[PairValue] = pairs.get(first).flatMap(_.get(second))

/** Format 2: pairs of glyph classes; a covered first glyph always matches, its class 0 pairs
  * included.
  */
private final case class ClassPairs(
    covered: Set[Int],
    firstClasses: Map[Int, Int],
    secondClasses: Map[Int, Int],
    secondCount: Int,
    values: Vector[PairValue]
) extends PairSubtable:
  def value(first: Int, second: Int): Option[PairValue] =
    Option.when(covered(first))(
      values(firstClasses.getOrElse(first, 0) * secondCount + secondClasses.getOrElse(second, 0))
    )
