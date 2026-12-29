package ua.org.wikimedia.mediawiki4s.wikitext.lua

import ua.org.wikimedia.mediawiki4s.wikitext.expand.ScriptPage
import ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto.Php
import ua.org.wikimedia.mediawiki4s.wikitext.lua.vm.Chunk

import LuaExtension.*

/** Libraries for modules that an extension of MediaWiki other than Scribunto has, such as
  * `mw.wikibase`: Lua files of its own with what they ask of PHP. [[LuaModules.having]] takes it.
  * Only this library can make others.
  */
trait LuaExtension:

  private[mediawiki4s] def libraries: Vector[Library]

  /** What the libraries are for one page. */
  private[mediawiki4s] def begin(page: ScriptPage): OnPage

private[mediawiki4s] object LuaExtension:

  /** A library.
    *
    * @param name
    *   as Lua has it, `mw.wikibase`
    * @param file
    *   gives the table of the library, whose `setupInterface` is called; its functions are in the
    *   global `mw_interface`
    * @param isLoaded
    *   whether each page has it from the start; else a module gets it by `require`
    */
  final case class Library(name: String, file: Chunk, isLoaded: Boolean)

  trait OnPage:

    /** What the file of `library` asks for. It is asked again when a call was given up, since the
      * modules then begin anew.
      */
    def functions(library: Library, calls: Calls): Functions

  /** The functions of `mw_interface`, and what `setupInterface` gets. */
  final case class Functions(all: Vector[(String, Vector[Php] => Vector[Php])], options: Php)

  /** What a function may do beside giving values. */
  trait Calls:

    /** Ends the function with an error of Lua, which a module can catch. */
    def fail(message: String): Nothing

    /** Counts the work of `count` steps. */
    def steps(count: Long): Unit

    /** What `text` holds in JSON, `None` when it is none; lists begin at 0. Its work is counted. */
    def json(text: String): Option[Php]
