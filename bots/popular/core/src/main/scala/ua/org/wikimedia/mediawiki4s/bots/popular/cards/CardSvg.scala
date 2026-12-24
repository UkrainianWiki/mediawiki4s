package ua.org.wikimedia.mediawiki4s.bots.popular.cards

/** One article of a card. */
final case class CardRow(rank: Int, name: String, views: Long)

/** A logo as a PNG of its own size in pixels. */
final case class Logo(png: Array[Byte], width: Int, height: Int)

/** What a card shows; `logos` by their file names on Commons, each look taking its own. */
/** A card's texts, its rows and its logos; `slots` is how many rows it is laid out for, the bars'
  * pitch, so a short list keeps the card's look. Fewer slots than [[CardSvg.DefaultRows]] keep the
  * default's pitch, the rows from the top.
  */
final case class Card(
    text: CardText,
    rows: Vector[CardRow],
    logos: Map[String, Logo],
    slots: Int
)

/** How a card's texts are drawn. */
enum TextForm:

  /** As SVG texts, set in the viewer's fonts and editable as layers: the folder's cards. */
  case Text

  /** As the outlines of their glyphs, the same in any viewer, with or without the fonts. */
  case Outlines(glyphs: Glyphs)

  /** A text at `x` on the baseline `y`, or ending there with [[Anchor.End]] ([[Svg.text]]). */
  private[cards] def text(
      id: String,
      x: Double,
      y: Double,
      content: String,
      face: Face,
      size: Double,
      fill: String,
      anchor: Anchor
  ): Element = this match
    case Text             => Svg.text(id, x, y, content, face, size, fill, anchor)
    case Outlines(glyphs) =>
      val drawn = TextForm.shown(content)
      val start = anchor match
        case Anchor.Start => x
        case Anchor.End   => x - glyphs.width(drawn, face, size)
      Svg.outlined(id, glyphs.outline(drawn, face, size, start, y), drawn, fill, 1)

  /** Lines of one text, each starting at `x`, the first on the baseline `y` ([[Svg.lines]]). */
  private[cards] def lines(
      id: String,
      x: Double,
      y: Double,
      lineHeight: Double,
      content: Vector[String],
      face: Face,
      size: Double,
      fill: String,
      opacity: Double
  ): Element = this match
    case Text             => Svg.lines(id, x, y, lineHeight, content, face, size, fill, opacity)
    case Outlines(glyphs) =>
      val drawn = content.map(TextForm.shown)
      val paths = drawn.zipWithIndex.map((line, index) =>
        glyphs.outline(line, face, size, x, y + index * lineHeight)
      )
      Svg.outlined(id, paths.mkString, drawn.filter(_.nonEmpty).mkString(" "), fill, opacity)

object TextForm:

  private val XmlSpace = "[ \\t\\r\\n]+"
  private val Space = " "

  /** The words a viewer shows of an SVG `<text>`: without the characters XML forbids, each run of
    * XML white space one space, none at the start or the end.
    */
  private def shown(content: String): String =
    Svg.allowed(content).split(XmlSpace).filter(_.nonEmpty).mkString(Space)

/** A card as SVG: the title and the period, a bar per article whose length follows its views, the
  * logos and the footer. Every layer a person may fill from a sheet has an id in Google Sheets
  * Sync's form (`#name.1`).
  */
object CardSvg:

  /** The rows a card is laid out for unless a person asks for another count. */
  val DefaultRows: Int = 10

  /** The least size, in pixels, a text of a row may be set in: a name shrunk to its smallest. */
  val MinTextSize: Double = 12.0

  /** The counts of rows whose every text stays at least [[MinTextSize]] on both shapes
    * ([[smallestText]]): measured with the layout's shares, the square's names, shrunk to 75% of
    * the bars' text, end it.
    */
  val RowRange: Range = 1 to 13

  private val Margin = 64.0
  private val StoryMargin = 72.0
  private val Gap = 24.0
  private val LineHeight = 1.2
  private val BarShare = 0.8
  private val TextShare = 0.42
  private val Baseline = 0.35
  private val ShrinkStep = 0.05
  private val SmallestShare = 0.75
  private val GridStep = 54.0
  private val GridOpacity = 0.06
  private val GridColour = "#ffffff"
  private val Ellipsis = "…"

  /** Where the parts of a card go on a shape. */
  private final case class Geometry(
      margin: Double,
      titleSize: Double,
      periodSize: Double,
      periodGap: Double,
      rowsTop: Double,
      rowsBottom: Double,
      barArea: Double,
      footerTop: Double,
      footerSize: Double,
      footerWidth: Double,
      logoBoxes: Vector[Box],
      namesAbove: Boolean
  )

  private final case class Box(x: Double, y: Double, w: Double, h: Double)

  /** Two sides of a bar or a card; half of a length. */
  private val Sides = 2

  /** The logos sit at the right of the footer band, so the bars take the card's width. */
  private val SquareGeometry: Geometry =
    val Area = Shape.Square.width - Sides * Margin
    val FooterTop = 950.0
    val LogoWidth = 150.0
    val LogoHeight = 100.0
    val Logos = Sides * LogoWidth + Gap
    val LogosLeft = Margin + Area - Logos
    Geometry(
      margin = Margin,
      titleSize = 38,
      periodSize = 60,
      periodGap = 72,
      rowsTop = 260,
      rowsBottom = 920,
      barArea = Area,
      footerTop = FooterTop,
      footerSize = 18,
      footerWidth = Area - Logos - Gap,
      logoBoxes = Vector(
        Box(LogosLeft, FooterTop, LogoWidth, LogoHeight),
        Box(LogosLeft + LogoWidth + Gap, FooterTop, LogoWidth, LogoHeight)
      ),
      namesAbove = false
    )

  private val StoryGeometry: Geometry =
    val Area = Shape.Story.width - Sides * StoryMargin
    val LogoTop = 1510.0
    val LogoHeight = 200.0
    val HalfWidth = (Area - Sides * Gap) / Sides
    Geometry(
      margin = StoryMargin,
      titleSize = 56,
      periodSize = 96,
      periodGap = 110,
      rowsTop = 380,
      rowsBottom = 1480,
      barArea = Area,
      footerTop = 1750,
      footerSize = 26,
      footerWidth = Area,
      logoBoxes = Vector(
        Box(StoryMargin, LogoTop, HalfWidth, LogoHeight),
        Box(StoryMargin + HalfWidth + Sides * Gap, LogoTop, HalfWidth, LogoHeight)
      ),
      namesAbove = true
    )

  private def geometry(shape: Shape): Geometry = shape match
    case Shape.Square => SquareGeometry
    case Shape.Story  => StoryGeometry

  /** The widest bar of a shape. */
  def barArea(shape: Shape): Double = geometry(shape).barArea

  /** Each bar `views ÷ first × area` long, never shorter than its `minimum` nor than the bar below
    * it, so the bars keep the list's order, and never longer than `area`.
    */
  def barWidths(rows: Vector[CardRow], area: Double, minimums: Vector[Double]): Vector[Double] =
    rows.headOption.fold(Vector.empty) { first =>
      val wanted = rows
        .zip(minimums)
        .map((row, minimum) =>
          math.min(area, math.max(row.views.toDouble / math.max(1L, first.views) * area, minimum))
        )
      wanted.scanRight(0.0)(math.max).init
    }

  /** How a row's texts are set in its bar. */
  private final case class RowText(
      lines: Vector[String],
      nameSize: Double,
      views: String,
      minimum: Double
  )

  /** A row's bar `height` tall, `offset` below the row's top; with `names`, each name stands above
    * its bar in that size, across the card's width, and the bar holds the rank and the views.
    */
  private final case class Bars(
      height: Double,
      pitch: Double,
      textSize: Double,
      padding: Double,
      offset: Double,
      names: Option[Double],
      widestRank: String
  ):
    def rankSlot(look: Look, measure: Measure): Double =
      measure.width(widestRank, look.bold, textSize) + textSize * FixedGap

  private val FixedGap = 0.6

  /** A name in two lines is set this much smaller, so both fit the bar. */
  private val WrapShare = 0.85

  /** On a story: the name's size, the bar's height (shares of a row) and the name's line. */
  private val NameShare = 0.28
  private val BarUnderName = 0.45
  private val NameLead = 1.35

  private def bars(shape: Shape, slots: Int): Bars =
    val g = geometry(shape)
    // Fewer rows than the default keep its sizes: larger texts would leave the card.
    val pitch = (g.rowsBottom - g.rowsTop) / math.max(slots, DefaultRows)
    val widest = slots.toString
    if g.namesAbove then
      val nameSize = pitch * NameShare
      val height = pitch * BarUnderName
      Bars(
        height,
        pitch,
        height * TextShare,
        height / Sides,
        nameSize * NameLead,
        Some(nameSize),
        widest
      )
    else
      val height = pitch * BarShare
      Bars(height, pitch, height * TextShare, height / Sides, 0, None, widest)

  /** The least size a text of a row is set in on `shape` with `slots` rows: the rank and the views,
    * or a name shrunk to its smallest (from the bars' text on the square, from its own size above
    * the bar on the story).
    */
  private[cards] def smallestText(shape: Shape, slots: Int): Double =
    val b = bars(shape, slots)
    math.min(b.textSize, b.names.getOrElse(b.textSize) * SmallestShare)

  /** Each row's shortest bar, with its name as long as the widest bar lets it be. */
  private def rowTexts(card: Card, look: Look, shape: Shape, measure: Measure): Vector[RowText] =
    val g = geometry(shape)
    card.rows.map(row => rowText(row, card, g.barArea, look, shape, measure))

  /** A row's texts set in a bar `width` long. */
  private def rowText(
      row: CardRow,
      card: Card,
      width: Double,
      look: Look,
      shape: Shape,
      measure: Measure
  ): RowText =
    val b = bars(shape, card.slots)
    val slot = b.rankSlot(look, measure)
    val views = card.text.views(row.views)
    val viewsWidth = measure.width(views, look.regular, b.textSize)
    val frame = Sides * b.padding + slot + b.textSize + viewsWidth
    b.names match
      case Some(nameSize) =>
        val (name, size) =
          fitted(row.name, geometry(shape).barArea, look.regular, nameSize, measure)
        RowText(Vector(name), size, views, frame)
      case None =>
        val room = width - frame
        val one = measure.width(row.name, look.regular, b.textSize)
        val wrapSize = b.textSize * WrapShare
        val two = halves(row.name, look.regular, wrapSize, measure)
        def widest(lines: Vector[String]) = lines.map(measure.width(_, look.regular, wrapSize)).max
        val narrowest = two.fold(one)(lines => math.min(one, widest(lines)))
        val (lines, size) =
          if one <= room then (Vector(row.name), b.textSize)
          else
            two.filter(widest(_) <= room) match
              case Some(wrapped) => (wrapped, wrapSize)
              case None          =>
                val (name, size) = fitted(row.name, room, look.regular, b.textSize, measure)
                (Vector(name), size)
        RowText(lines, size, views, frame + narrowest)

  /** The rows' texts in their bars, and the bars' lengths. */
  private def laidOut(
      card: Card,
      look: Look,
      shape: Shape,
      measure: Measure
  ): Vector[(RowText, Double)] =
    val widths = barWidths(card.rows, geometry(shape).barArea, minimums(card, look, shape, measure))
    card.rows
      .zip(widths)
      .map((row, width) => (rowText(row, card, width, look, shape, measure), width))

  /** The names a card shows cut, to be given shorter (the review table's `card_name`). */
  def cut(card: Card, look: Look, shape: Shape, measure: Measure): Vector[String] =
    card.rows.zip(laidOut(card, look, shape, measure)).collect {
      case (row, (text, _)) if words(text.lines.mkString(" ")) != words(row.name) => row.name
    }

  private def words(text: String): Vector[String] = text.trim.split("\\s+").toVector

  /** The name at the row's size if it fits, else smaller by steps down to 75%, else cut. */
  private def fitted(
      name: String,
      room: Double,
      face: Face,
      size: Double,
      measure: Measure
  ): (String, Double) =
    val steps = Iterator
      .iterate(1.0)(_ - ShrinkStep)
      .takeWhile(_ >= SmallestShare - ShrinkStep / Sides)
      .map(_ * size)
    steps.find(s => measure.width(name, face, s) <= room) match
      case Some(fits) => (name, fits)
      case None       =>
        val smallest = size * SmallestShare
        val cut = (name.length - 1 to 0 by -1).iterator
          .map(n => name.take(n).trim + Ellipsis)
          .find(measure.width(_, face, smallest) <= room)
          .getOrElse(Ellipsis)
        (cut, smallest)

  /** The minimum length of each row's bar on a shape, for the sheet's widths. */
  /** The name in two lines as even as its spaces allow; `None` for one word. */
  private def halves(
      name: String,
      face: Face,
      size: Double,
      measure: Measure
  ): Option[Vector[String]] =
    val words = name.split(" ").filter(_.nonEmpty).toVector
    Option.when(words.size > 1)(
      (1 until words.size)
        .map(at => Vector(words.take(at).mkString(" "), words.drop(at).mkString(" ")))
        .minBy(_.map(measure.width(_, face, size)).max)
    )

  def minimums(card: Card, look: Look, shape: Shape, measure: Measure): Vector[Double] =
    rowTexts(card, look, shape, measure).map(_.minimum)

  /** Words in lines no wider than `width`. */
  private def wrapped(
      text: String,
      width: Double,
      face: Face,
      size: Double,
      measure: Measure
  ): Vector[String] =
    text
      .split(" ")
      .filter(_.nonEmpty)
      .foldLeft(Vector.empty[String]) { (lines, word) =>
        lines.lastOption match
          case Some(last) if measure.width(s"$last $word", face, size) <= width =>
            lines.init :+ s"$last $word"
          case _ => lines :+ word
      }

  /** The card with its texts as SVG texts. */
  def render(card: Card, look: Look, shape: Shape, measure: Measure): String =
    render(card, look, shape, measure, TextForm.Text)

  /** The card laid out with `measure`'s widths, its texts drawn as `form` says. */
  def render(card: Card, look: Look, shape: Shape, measure: Measure, form: TextForm): String =
    val g = geometry(shape)
    val b = bars(shape, card.slots)
    val (texts, widths) = laidOut(card, look, shape, measure).unzip
    val textWidth = shape.width - Sides * g.margin
    val title =
      if look.uppercase then card.text.title.toUpperCase(card.text.locale) else card.text.title
    val titleLines = wrapped(title, textWidth, look.bold, g.titleSize, measure)
    val titleTop = g.margin + g.titleSize
    val titleStep = g.titleSize * LineHeight
    // A period of days rather than a year is set smaller until it fits the card's width.
    val periodWidth = measure.width(card.text.period, look.bold, g.periodSize)
    val periodSize = math.min(g.periodSize, g.periodSize * textWidth / periodWidth)
    val periodY = titleTop + (titleLines.size - 1) * titleStep + g.periodGap
    val footerSize = g.footerSize
    val footerLines = wrapped(card.text.footer, g.footerWidth, look.italic, footerSize, measure)
    val background = Svg.rect(None, 0, 0, shape.width, shape.height, 0, look.background, 1)
    val grid =
      if !look.grid then Vector.empty
      else
        def steps(length: Int) =
          Iterator.iterate(GridStep)(_ + GridStep).takeWhile(_ < length).toVector
        steps(shape.width).map(x => Svg.line(x, 0, x, shape.height, GridColour, GridOpacity)) ++
          steps(shape.height).map(y => Svg.line(0, y, shape.width, y, GridColour, GridOpacity))
    val header = Vector(
      form.lines(
        "#title",
        g.margin,
        titleTop,
        titleStep,
        titleLines,
        look.bold,
        g.titleSize,
        look.titleFill,
        1
      ),
      form.text(
        "#period",
        g.margin,
        periodY,
        card.text.period,
        look.bold,
        periodSize,
        look.periodFill,
        Anchor.Start
      )
    )
    val slot = b.rankSlot(look, measure)
    val rows = card.rows.zip(texts).zip(widths).flatMap { case ((row, text), width) =>
      val n = row.rank
      val rowTop = g.rowsTop + (n - 1) * b.pitch
      val top = rowTop + b.offset
      val baseline = top + b.height / Sides + b.textSize * Baseline
      val (nameX, nameY, nameFill) = b.names match
        case Some(nameSize) => (g.margin, rowTop + nameSize, look.titleFill)
        case None           => (g.margin + b.padding + slot, baseline, look.barText)
      val radius = look.barRadius.getOrElse(b.height / Sides)
      Vector(
        Svg.rect(Some(s"#bar.$n"), g.margin, top, width, b.height, radius, look.barFill, 1),
        form.text(
          s"#rank.$n",
          g.margin + b.padding,
          baseline,
          n.toString,
          look.bold,
          b.textSize,
          look.barText,
          Anchor.Start
        ),
        if text.lines.size == 1 then
          form.text(
            s"#name.$n",
            nameX,
            nameY,
            text.lines.head,
            look.regular,
            text.nameSize,
            nameFill,
            Anchor.Start
          )
        else
          val step = text.nameSize * LineHeight
          form.lines(
            s"#name.$n",
            nameX,
            top + b.height / Sides - step / Sides + text.nameSize * Baseline,
            step,
            text.lines,
            look.regular,
            text.nameSize,
            nameFill,
            1
          )
        ,
        form.text(
          s"#views.$n",
          g.margin + width - b.padding,
          baseline,
          text.views,
          look.regular,
          b.textSize,
          look.barText,
          Anchor.End
        )
      )
    }
    // Each logo keeps its own place and id: a missing one leaves its place empty.
    val logos = look.logoFiles.zip(g.logoBoxes).zipWithIndex.flatMap { case ((file, box), index) =>
      card.logos.get(file).map { logo =>
        val scale = math.min(box.w / logo.width, box.h / logo.height)
        val (w, h) = (logo.width * scale, logo.height * scale)
        Svg.image(
          s"#logo.${index + 1}",
          box.x + (box.w - w) / Sides,
          box.y + (box.h - h) / Sides,
          w,
          h,
          logo.png
        )
      }
    }
    val footer = form.lines(
      "#footer",
      g.margin,
      g.footerTop + footerSize,
      footerSize * LineHeight,
      footerLines,
      look.italic,
      footerSize,
      look.footerFill,
      look.footerOpacity
    )
    Svg.document(
      shape.width,
      shape.height,
      (background +: grid) ++ header ++ rows ++ logos :+ footer
    )
