package ua.org.wikimedia.mediawiki4s.wikitext.math

/** The fonts of commands, and the letters of Unicode that stand for the letters of a font. */
private[math] object Fonts:

  val Normal: String = "normal"
  val Bold: String = "bold"
  val Italic: String = "italic"
  val BoldItalic: String = "bold-italic"
  private val Script = "script"

  /** The letters of each font by the plain ones (`mathvariant.json`). */
  private lazy val letters: Map[String, Map[Int, String]] =
    SmallJson.read(Commands.resource("mathvariant.json")) match
      case SmallJson.Fields(fonts) =>
        fonts.collect { case (font, SmallJson.Fields(values)) =>
          font -> values.collect { case (plain, SmallJson.Text(letter)) =>
            plain.codePointAt(0) -> letter
          }.toMap
        }.toMap
      case _ => Map.empty

  /** The font that `command` sets inside `around`, if it sets one (`macroFont`). */
  def setBy(command: String, around: Font): Option[Font] =
    Commands
      .of(command)
      .flatMap(_.writing)
      .collect:
        case Writing.MathFont(font)     => named(command, font, around)
        case Writing.SetFont(font)      => named(command, font, around)
        case Writing.HandleOperatorName => around.copy(variant = Some(Normal))
        case Writing.TextFont(font)     => ofText(font)
        case Writing.HBox               => Font.Empty

  /** The font of a text macro, as `\textbf`. */
  def ofText(font: Option[String]): Font = font.filter(_ != Normal).fold(Font.Empty)(Font.of)

  /** `MMLParsingUtil::getFontArgs` */
  private def named(command: String, font: String, around: Font): Font =
    command match
      case "\\cal" | "\\mathcal" => Font(Some(Script), Some("-tex-calligraphic"))
      case "\\it" | "\\mathit"   => Font(Some(Italic), Some(font))
      // \boldsymbol keeps \mathrm bold
      case "\\mathrm" if around.variant.contains(BoldItalic) => Font.of(BoldItalic)
      case "\\mathrm"                                        => Font.of(Normal)
      case "\\emph"                                          =>
        around.variant match
          case None         => Font.of(Italic)
          case Some(Italic) => Font.of(Normal)
          case Some(_)      => Font.Empty
      case _ => Font.of(font)

  /** A text and its attributes, whose font, but for the normal one, went into the letters
    * (`changeUnicodeFontInput`).
    */
  def written(text: String, attributes: Attributes): (String, Attributes) =
    attributes.get(Font.VariantTag).filter(_ != Normal) match
      case None       => (text, attributes)
      case Some(font) =>
        val ofFont = letters.getOrElse(font, Map.empty)
        val changed = StringBuilder()
        text.codePoints.forEach: point =>
          changed.append(ofFont.getOrElse(point, Character.toString(point))): Unit
        (changed.toString, attributes.removed(Font.VariantTag))
