package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.awt.Font
import java.io.ByteArrayInputStream
import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

/** A TrueType file of the host that draws Cyrillic, for the specs that measure real text; none on a
  * bare host.
  */
object SystemFont:
  private val Folders = Vector("/usr/share/fonts", "/usr/local/share/fonts", "/Library/Fonts")
  private val Sample = "Україна"

  lazy val bytes: Option[Array[Byte]] =
    Folders
      .map(Path.of(_))
      .filter(Files.isDirectory(_))
      .iterator
      .flatMap(folder =>
        Using.resource(Files.walk(folder))(
          _.iterator.asScala.filter(_.toString.toLowerCase.endsWith(".ttf")).toVector.sorted
        )
      )
      .map(Files.readAllBytes)
      .find(bytes =>
        Try(Font.createFont(Font.TRUETYPE_FONT, ByteArrayInputStream(bytes))).toOption
          .exists(_.canDisplayUpTo(Sample) == -1)
      )
