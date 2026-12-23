package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import scala.util.{Failure, Success, Try}

import org.apache.fontbox.ttf.TTFParser
import org.apache.pdfbox.io.RandomAccessReadBuffer
import org.scalatest.Assertions
import sttp.client4.DefaultSyncBackend
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.bots.popular.LiveSources
import ua.org.wikimedia.mediawiki4s.pageviews.SliceStore

/** The six pinned fonts as the bot loads them: fetched once from their pinned addresses into the
  * bot's default cache and checked against their SHA-256, so a host that ran the bot has them.
  */
object TestFonts:

  private lazy val pinned: Try[Map[Face, Array[Byte]]] = Try(
    Fonts.load(
      SliceStore.defaultFolder(sys.env).resolve(LiveSources.FontsFolder),
      HttpFetch(DefaultSyncBackend(), UserAgent.Default)
    )
  )

  /** The fonts, or the spec cancelled with the reason; under CI, where they must be at hand, a
    * failure.
    */
  def require(): Map[Face, Array[Byte]] = pinned match
    case Success(fonts) => fonts
    case Failure(error) =>
      val reason = s"the pinned fonts are not at hand: ${error.getMessage}"
      if sys.env.contains("CI") then Assertions.fail(reason) else Assertions.cancel(reason)

  /** The font's units per em, the size at which a width is the font's own units. */
  def unitsPerEm(bytes: Array[Byte]): Int =
    TTFParser().parse(RandomAccessReadBuffer(bytes)).getHeader.getUnitsPerEm
