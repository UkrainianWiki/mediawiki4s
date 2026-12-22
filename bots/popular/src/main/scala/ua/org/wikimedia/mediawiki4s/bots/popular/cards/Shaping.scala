package ua.org.wikimedia.mediawiki4s.bots.popular.cards

/** What the JDK's shaper (its copy of HarfBuzz, with the JDK's own glyph mapper in front) does with
  * characters that are not drawn by a glyph of their own: the default ignorables and the format
  * characters a font lacks, which it draws with no width, and the spaces and hyphen a font lacks,
  * which it draws with the space's or the hyphen's glyph. The rest of shaping (a letter the font
  * lacks decomposed into ones it has, Thai, Lao and Khmer vowels, ligature characters) is not
  * followed: a card's text in Ukrainian or English never needs it, and `FontMeasureSpec` pins the
  * characters it leaves out.
  */
private[cards] object Shaping:

  /** How a character is measured. */
  enum Kind:
    /** By its glyph, or the substitute of a space or hyphen the font lacks. */
    case Drawn

    /** With no width, passed over when the shaper looks for a pair to kern. */
    case Ignorable

  /** The width HarfBuzz gives a space the font lacks, drawn with the space's glyph. */
  enum SpaceWidth:
    /** An em divided into so many parts, rounded. */
    case EmPart(parts: Int)

    /** Four eighteenths of an em, the medium mathematical space. */
    case MathSpace

    /** The width of the font's first digit. */
    case Figure

    /** The width of the font's full stop, else its comma. */
    case Punctuation

    /** Half the font's space. */
    case Narrow

    /** The font's space. */
    case Space

  /** HarfBuzz's default ignorables (`is_default_ignorable`), which it hides and passes over, as the
    * copy the JDK bundles does (Temurin, Oracle's, GraalVM's and Liberica's JDKs). A JDK built on
    * the system's HarfBuzz (a Linux distribution's) may let the Mongolian variation selectors and
    * the tag characters stop a pair.
    */
  private val PassedOver: Vector[Range] = Vector(
    0x00ad to 0x00ad,
    0x034f to 0x034f,
    0x061c to 0x061c,
    0x17b4 to 0x17b5,
    0x180b to 0x180e,
    0x200b to 0x200f,
    0x202a to 0x202e,
    0x2060 to 0x206f,
    0xfe00 to 0xfe0f,
    0xfeff to 0xfeff,
    0xfff0 to 0xfff8,
    0x1d173 to 0x1d17a,
    0xe0000 to 0xe0fff
  )

  /** The format characters the JDK draws with its invisible glyph when the font lacks them
    * (`CMap.getFormatCharGlyph`); those that are not default ignorables (the line and paragraph
    * separators) stop a pair.
    */
  private val InvisibleWhenMissing: Vector[Range] =
    Vector(0x200c to 0x200f, 0x2028 to 0x202e, 0x206a to 0x206f)

  /** HarfBuzz's `space_fallback_type`, as the JDK's copy has it: the spaces it draws with the
    * space's glyph.
    */
  val SpaceFallbacks: Map[Int, SpaceWidth] = Map(
    0x00a0 -> SpaceWidth.Space,
    0x2000 -> SpaceWidth.EmPart(2),
    0x2001 -> SpaceWidth.EmPart(1),
    0x2002 -> SpaceWidth.EmPart(2),
    0x2003 -> SpaceWidth.EmPart(1),
    0x2004 -> SpaceWidth.EmPart(3),
    0x2005 -> SpaceWidth.EmPart(4),
    0x2006 -> SpaceWidth.EmPart(6),
    0x2007 -> SpaceWidth.Figure,
    0x2008 -> SpaceWidth.Punctuation,
    0x2009 -> SpaceWidth.EmPart(5),
    0x200a -> SpaceWidth.EmPart(16),
    0x202f -> SpaceWidth.Narrow,
    0x205f -> SpaceWidth.MathSpace,
    0x3000 -> SpaceWidth.EmPart(1)
  )

  /** The medium mathematical space: so many eighteenths of an em. */
  val MathSpaceEighteenths: Long = 4
  val Eighteenths: Long = 18

  /** U+2011, drawn with the glyph of U+2010 when the font lacks its own. */
  val NonBreakingHyphen: Int = 0x2011
  val Hyphen: Int = 0x2010

  def invisibleWhenMissing(codePoint: Int): Boolean =
    InvisibleWhenMissing.exists(_.contains(codePoint))

  def kindOf(codePoint: Int): Kind =
    if passedOver(codePoint) then Kind.Ignorable else Kind.Drawn

  /** A default ignorable: also of no script, as the JDK's own table of scripts has them all
    * (`sun.font.ScriptRunData`), where Java's puts some in a script (U+180B in Mongolian).
    */
  def passedOver(codePoint: Int): Boolean = PassedOver.exists(_.contains(codePoint))
