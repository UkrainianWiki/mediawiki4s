package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.lang.Character.UnicodeScript
import java.util.Locale

import scala.collection.mutable

/** What the outlines cannot draw as a viewer would set the text: they place each glyph where the
  * measurer lays it out, left to right, so a text that needs bidi reordering, complex-script
  * shaping or the placing of a combining mark comes out wrong, and a character the face lacks comes
  * out as its missing glyph.
  */
object OutlineCheck:

  /** The scripts that need shaping, whose glyphs change shape or place with their neighbours: not
    * the JDK's own set (`FontUtilities.isComplexCharCode`, which leaves out Syriac, Thaana and Lao
    * and takes in Hangul Jamo), but the scripts known to need it. Hebrew and Arabic are among them,
    * though their right-to-left characters are refused first; Hangul Jamo, which no pinned font
    * has, is refused as a character the font lacks.
    */
  val ComplexScripts: Set[UnicodeScript] = Set(
    UnicodeScript.HEBREW,
    UnicodeScript.ARABIC,
    UnicodeScript.SYRIAC,
    UnicodeScript.THAANA,
    UnicodeScript.DEVANAGARI,
    UnicodeScript.BENGALI,
    UnicodeScript.GURMUKHI,
    UnicodeScript.GUJARATI,
    UnicodeScript.ORIYA,
    UnicodeScript.TAMIL,
    UnicodeScript.TELUGU,
    UnicodeScript.KANNADA,
    UnicodeScript.MALAYALAM,
    UnicodeScript.SINHALA,
    UnicodeScript.THAI,
    UnicodeScript.LAO,
    UnicodeScript.TIBETAN,
    UnicodeScript.MYANMAR,
    UnicodeScript.KHMER
  )

  private val RightToLeft: Set[Byte] =
    Set(Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC)

  /** The bidi embedding, override and isolate marks (LRE, RLE, PDF, LRO, RLO; LRI, RLI, FSI, PDI):
    * the measurer draws them with nothing, but a viewer reorders the text around them.
    */
  val BidiControls: Vector[Range] = Vector(0x202a to 0x202e, 0x2066 to 0x2069)

  private val Marks: Set[Int] = Set(
    Character.NON_SPACING_MARK.toInt,
    Character.COMBINING_SPACING_MARK.toInt,
    Character.ENCLOSING_MARK.toInt
  )

  /** Why `text`, drawn in `face` as the outlines of `glyphs`, would come out wrong, naming the
    * first character and the text: a right-to-left character (bidi class R or AL), a bidi
    * embedding, override or isolate mark ([[BidiControls]]), a character of one of
    * [[ComplexScripts]], a combining mark (but an ignorable, drawn with nothing by the measurer
    * too), or a character the face's font lacks; `None` when it would come out right.
    */
  def problem(text: String, face: Face, glyphs: FontGlyphs): Option[String] =
    val codePoints = text.codePoints.toArray.toVector
    def found(what: String, codePoint: Int) = f"$what, U+$codePoint%04X, in '$text'"
    codePoints
      .find(codePoint => RightToLeft.contains(Character.getDirectionality(codePoint)))
      .map(found("a right-to-left character", _))
      .orElse(
        codePoints
          .find(codePoint => BidiControls.exists(_.contains(codePoint)))
          .map(found("a bidi embedding, override or isolate mark", _))
      )
      .orElse(
        codePoints
          .find(codePoint => ComplexScripts.contains(UnicodeScript.of(codePoint)))
          .map(codePoint => found(s"a character of the ${scriptName(codePoint)} script", codePoint))
      )
      .orElse(
        codePoints
          .find(codePoint =>
            Marks.contains(Character.getType(codePoint)) &&
              Shaping.kindOf(codePoint) == Shaping.Kind.Drawn
          )
          .map(found("a combining mark", _))
      )
      .orElse(glyphs.missing(text, face).map(found(s"a character ${face.family} lacks", _)))

  private def scriptName(codePoint: Int): String =
    UnicodeScript.of(codePoint).toString.toLowerCase(Locale.ROOT).capitalize

/** Draws as `glyphs` does and keeps, for each face, the first text it drew that would come out
  * wrong ([[OutlineCheck.problem]]); for one thread.
  */
final class CheckedGlyphs(glyphs: FontGlyphs) extends Glyphs:

  private val found = mutable.Map.empty[Face, String]

  def width(text: String, face: Face, size: Double): Double = glyphs.width(text, face, size)

  def outline(text: String, face: Face, size: Double, x: Double, baseline: Double): String =
    if !found.contains(face) then
      OutlineCheck.problem(text, face, glyphs).foreach(found.update(face, _))
    glyphs.outline(text, face, size, x, baseline)

  /** The problem of a text drawn in one of `look`'s faces, its regular face's first, then its bold
    * and its italic one's; `None` when none came out wrong.
    */
  def problem(look: Look): Option[String] =
    Vector(look.regular, look.bold, look.italic).flatMap(found.get).headOption
