package ua.org.wikimedia.mediawiki4s.wikitext.math

/** How a command changes the style for one of its arguments, by the table of the extension Math. */
private[math] enum StyleChange(val key: String):
  case Display extends StyleChange("display")
  case Text extends StyleChange("text")
  case Script extends StyleChange("script")
  case ScriptScript extends StyleChange("scriptscript")
  case Numerator extends StyleChange("num")
  case Denominator extends StyleChange("denom")
  case Lower extends StyleChange("sub")
  case Upper extends StyleChange("sup")

/** The style in which TeX sets a part of a formula: 0 on a line of its own, 1 in a text, 2 for
  * scripts, 3 for scripts of scripts. (`RenderContext.php` counts them in twos, with 1 for
  * cramped.)
  */
private[math] final case class MathStyle(level: Int):

  def isDisplay: Boolean = level == 0

  /** The `scriptlevel` of MathML. */
  def scriptLevel: Int = math.max(0, level - 1)

  /** `RenderContext::nextStyle`. Whether the style is cramped is not kept: nothing asks it. */
  def changed(by: Option[StyleChange]): MathStyle =
    by match
      case None                                                  => this
      case Some(StyleChange.Display)                             => MathStyle.Display
      case Some(StyleChange.Text)                                => MathStyle.Text
      case Some(StyleChange.Script)                              => MathStyle.Script
      case Some(StyleChange.ScriptScript)                        => MathStyle.ScriptScript
      case Some(StyleChange.Numerator | StyleChange.Denominator) =>
        MathStyle(math.min(level + 1, MathStyle.ScriptScript.level))
      case Some(StyleChange.Lower | StyleChange.Upper) =>
        if level < MathStyle.Script.level then MathStyle.Script else MathStyle.ScriptScript

private[math] object MathStyle:
  val Display: MathStyle = MathStyle(0)
  val Text: MathStyle = MathStyle(1)
  val Script: MathStyle = MathStyle(2)
  val ScriptScript: MathStyle = MathStyle(3)
