package ua.org.wikimedia.mediawiki4s.wikitext.lua.vm

/** What one page's Lua has made and used. */
private[mediawiki4s] final class Meter:

  // scalafix:off DisableSyntax.var
  private var ids = 0
  private var taken = 0L
  // scalafix:on DisableSyntax.var

  /** A number for a new table or function. */
  def newId(): Int =
    ids += 1
    ids

  /** `bytes` are about to be used. */
  def take(bytes: Long): Unit = taken += bytes

  /** All bytes that were taken so far, those of what is gone too. */
  def bytes: Long = taken
