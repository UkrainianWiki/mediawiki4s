package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.security.MessageDigest
import java.util.HexFormat

/** The front-end files the bot serves from its own resources, so a page needs no other host. Where
  * the pinned ones come from, and their licences, is in `assets/NOTICE.md` beside them.
  */
object Assets:

  /** A file of another project, kept byte for byte as its release has it. */
  final case class Pinned(file: String, version: String, sha256: String)

  /** htmx, from the npm package `htmx.org`. */
  val Htmx: Pinned = Pinned(
    "htmx.min.js",
    "4.0.2",
    "fd25ba3fe5e44768756f23862a6daa4f928192199a121e825e882e719bc8aabd"
  )

  /** Wikimedia Codex's stylesheet, from the npm package `@wikimedia/codex`. */
  val Codex: Pinned = Pinned(
    "codex.style.css",
    "2.9.0",
    "e5bef377a6be29d5fc8fb6b61d8e73b3c36c9e47147ab9dc13824a95c76f49ed"
  )

  /** The pages' own CSS, their layout only. */
  def PageCss: Array[Byte] = resource("page.css")

  /** The file's bytes; an `IllegalStateException` naming it when they are not the pinned ones. */
  def bytes(pinned: Pinned): Array[Byte] =
    val content = resource(pinned.file)
    val hash = HexFormat.of.formatHex(MessageDigest.getInstance("SHA-256").digest(content))
    if hash != pinned.sha256 then
      throw IllegalStateException(
        s"the file ${pinned.file} is not the pinned one: its hash differs"
      )
    content

  private def resource(file: String): Array[Byte] =
    Option(getClass.getResourceAsStream(s"assets/$file")) match
      case None         => throw IllegalStateException(s"the file $file is not in the resources")
      case Some(stream) =>
        try stream.readAllBytes
        finally stream.close()
