package ua.org.wikimedia.mediawiki4s.bots.popular.cards

/** One article of a card. */
final case class CardRow(rank: Int, name: String, views: Long)

/** A logo as a PNG of its own size in pixels. */
final case class Logo(png: Array[Byte], width: Int, height: Int)

/** What a card shows; `logos` by their file names on Commons, each look taking its own. */
final case class Card(text: CardText, rows: Vector[CardRow], logos: Map[String, Logo])

/** A card as SVG: the title and the period, a bar per article whose length follows its views, the
  * logos and the footer. Every layer a person may fill from a sheet has an id in Google Sheets
  * Sync's form (`#name.1`).
  */
object CardSvg:

  /** The articles a card holds at most. */
  val CardRows: Int = 10

  private val Margin = 64.0
  private val StoryMargin = 72.0
  private val LogoColumn = 220.0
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
  private val WidestRank = "10"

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
      logoBoxes: Vector[Box]
  )

  private final case class Box(x: Double, y: Double, w: Double, h: Double)

  /** Two sides of a bar or a card; half of a length. */
  private val Sides = 2

  private val SquareGeometry: Geometry =
    val Area = Shape.Square.width - Sides * Margin - LogoColumn - Gap
    val RowsTop = 260.0
    val RowsBottom = 950.0
    val LogoHeight = 200.0
    val Column = Margin + Area + Gap
    val Middle = (RowsTop + RowsBottom) / Sides
    Geometry(
      margin = Margin,
      titleSize = 38,
      periodSize = 60,
      periodGap = 72,
      rowsTop = RowsTop,
      rowsBottom = RowsBottom,
      barArea = Area,
      footerTop = 970,
      footerSize = 18,
      logoBoxes = Vector(
        Box(Column, Middle - Gap - LogoHeight, LogoColumn, LogoHeight),
        Box(Column, Middle + Gap, LogoColumn, LogoHeight)
      )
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
      logoBoxes = Vector(
        Box(StoryMargin, LogoTop, HalfWidth, LogoHeight),
        Box(StoryMargin + HalfWidth + Sides * Gap, LogoTop, HalfWidth, LogoHeight)
      )
    )

  private def geometry(shape: Shape): Geometry = shape match
    case Shape.Square => SquareGeometry
    case Shape.Story  => StoryGeometry

  /** The widest bar of a shape. */
  def barArea(shape: Shape): Double = geometry(shape).barArea

  /** Each bar `views ÷ first × area` long, but never shorter than its `minimum`. */
  def barWidths(rows: Vector[CardRow], area: Double, minimums: Vector[Double]): Vector[Double] =
    rows.headOption.fold(Vector.empty)(first =>
      rows
        .zip(minimums)
        .map((row, minimum) =>
          math.max(row.views.toDouble / math.max(1L, first.views) * area, minimum)
        )
    )

  /** How a row's texts are set in its bar. */
  private final case class RowText(name: String, nameSize: Double, views: String, minimum: Double)

  private final case class Bars(height: Double, pitch: Double, textSize: Double, padding: Double):
    def rankSlot(look: Look, measure: Measure): Double =
      measure.width(WidestRank, look.bold, textSize) + textSize * FixedGap

  private val FixedGap = 0.6

  private def bars(shape: Shape): Bars =
    val g = geometry(shape)
    val pitch = (g.rowsBottom - g.rowsTop) / CardRows
    val height = pitch * BarShare
    Bars(height, pitch, height * TextShare, height / Sides)

  private def rowTexts(card: Card, look: Look, shape: Shape, measure: Measure): Vector[RowText] =
    val g = geometry(shape)
    val b = bars(shape)
    val slot = b.rankSlot(look, measure)
    card.rows.map { row =>
      val views = card.text.views(row.views)
      val viewsWidth = measure.width(views, look.regular, b.textSize)
      val room = g.barArea - (Sides * b.padding + slot + b.textSize + viewsWidth)
      val (name, size) = fitted(row.name, room, look.regular, b.textSize, measure)
      val minimum =
        Sides * b.padding + slot + measure.width(name, look.regular, size) + b.textSize + viewsWidth
      RowText(name, size, views, minimum)
    }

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

  def render(card: Card, look: Look, shape: Shape, measure: Measure): String =
    val g = geometry(shape)
    val b = bars(shape)
    val texts = rowTexts(card, look, shape, measure)
    val widths = barWidths(card.rows, g.barArea, texts.map(_.minimum))
    val textWidth = shape.width - Sides * g.margin
    val title =
      if look.uppercase then card.text.title.toUpperCase(card.text.locale) else card.text.title
    val titleLines = wrapped(title, textWidth, look.bold, g.titleSize, measure)
    val titleTop = g.margin + g.titleSize
    val titleStep = g.titleSize * LineHeight
    val periodY = titleTop + (titleLines.size - 1) * titleStep + g.periodGap
    val footerSize = g.footerSize
    val footerLines = wrapped(card.text.footer, textWidth, look.italic, footerSize, measure)
    val background = Svg.rect(None, 0, 0, shape.width, shape.height, 0, look.background, 1)
    val grid =
      if !look.grid then Vector.empty
      else
        def steps(length: Int) =
          Iterator.iterate(GridStep)(_ + GridStep).takeWhile(_ < length).toVector
        steps(shape.width).map(x => Svg.line(x, 0, x, shape.height, GridColour, GridOpacity)) ++
          steps(shape.height).map(y => Svg.line(0, y, shape.width, y, GridColour, GridOpacity))
    val header = Vector(
      Svg.lines(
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
      Svg.text(
        "#period",
        g.margin,
        periodY,
        card.text.period,
        look.bold,
        g.periodSize,
        look.periodFill,
        Anchor.Start
      )
    )
    val slot = b.rankSlot(look, measure)
    val rows = card.rows.zip(texts).zip(widths).flatMap { case ((row, text), width) =>
      val n = row.rank
      val top = g.rowsTop + (n - 1) * b.pitch
      val baseline = top + b.height / Sides + b.textSize * Baseline
      val radius = look.barRadius.getOrElse(b.height / Sides)
      Vector(
        Svg.rect(Some(s"#bar.$n"), g.margin, top, width, b.height, radius, look.barFill, 1),
        Svg.text(
          s"#rank.$n",
          g.margin + b.padding,
          baseline,
          n.toString,
          look.bold,
          b.textSize,
          look.barText,
          Anchor.Start
        ),
        Svg.text(
          s"#name.$n",
          g.margin + b.padding + slot,
          baseline,
          text.name,
          look.regular,
          text.nameSize,
          look.barText,
          Anchor.Start
        ),
        Svg.text(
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
    val logos = look.logoFiles.flatMap(card.logos.get).zip(g.logoBoxes).zipWithIndex.map {
      case ((logo, box), index) =>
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
    val footer = Svg.lines(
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
