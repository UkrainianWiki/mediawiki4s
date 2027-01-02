package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.Span

/** Why a piece of a page is not as MediaWiki would have it. `call` is the outermost call or
  * parameter of the page in which it happened, a tag of the page or the page as a whole: that is
  * left as it was written, unless the [[Problem.Kind]] says otherwise. For a link or a tag that
  * stands in the page itself the HTML of a page tells the stretch between two calls, and the whole
  * page where the place is not certain.
  */
final case class Problem(kind: Problem.Kind, call: Span)

object Problem:

  /** More cases may come in any release, so a `match` needs a last `case _`. */
  enum Kind:

    /** A parser function that this module does not have, or not for what the call gives it, by
      * MediaWiki's id (`invoke`; `displaytitle` for a title with markup).
      */
    case NoFunction(id: String)

    /** A variable that this module does not have, or not for the wiki's language or the time, by
      * MediaWiki's id (`numberofarticles`; `currentyear` in Arabic).
      */
    case NoVariable(id: String)

    /** A function that writes numbers, words or dates in the language `code`, whose rules this
      * module does not have.
      */
    case NoLanguage(code: String)

    /** What languages are called in the language `code`: the [[LanguageNames]] given do not have
      * it, and none were given perhaps.
      */
    case NoLanguageNames(code: String)

    /** A function or a field of Scribunto's libraries that this library does not have, by its name
      * in Lua (`mw.title.getContent`).
      */
    case NoLuaFunction(name: String)

    /** A library of a wiki's modules that this library does not have, by its name in Lua
      * (`mw.wikibase`). It is a problem as soon as a module looks for it.
      */
    case NoLuaLibrary(name: String)

    /** The [[PageSource]] does not know about this page, which `{{…}}`, `#ifexist` or a link needs.
      * The link looks as one to a page that is there. Also when only the page's content model is
      * not known, which `mw.loadJsonData` needs.
      */
    case PageNotKnown(title: PageTitle)

    /** What pages take of Wikidata is asked of a source that does not know about the item or the
      * property `id` (`Q42`), whose text of it is no entity, or that cannot tell what a page asks:
      * then `id` is that, as the title of the page whose item is not known.
      */
    case ItemNotKnown(id: String)

    /** A value of Wikidata of the type `name` (`wikibase-lexeme`), which this library cannot write
      * as text.
      */
    case NoValueType(name: String)

    /** A page of another wiki, which has the prefix `name`. */
    case OtherWiki(name: String)

    /** A file that the page shows, or whose address it gives (`[[Media:…]]`), when the source does
      * not know about it or it is no picture (sound, video, a book); of `{{filepath:…}}` one that
      * is no picture, or has no size, and is asked for in one.
      */
    case NoFile(name: FileName)

    /** A tag whose text only an extension reads, by its name in small letters (`gallery`). The page
      * shows that text as it is written.
      */
    case NoTag(name: String)

    /** A code stands there without its colours, which nothing here could tell for the language
      * `name`, as Pygments calls it (`asm`).
      */
    case NoHighlighting(name: String)

    /** A formula has `qid`, by which the wiki makes links of its signs to what they stand for, and
      * there are no items here to tell that. The formula stands there without the links.
      */
    case NoFormulaLinks

    /** The data of a map are no GeoJSON. The page tells so as the wiki does, but without the list
      * of the rules that they do not follow.
      */
    case MapErrors

    /** The [[PageSource]] did not look for the picture of a `<timeline>`, or could not: the page
      * has its address, but nobody knows whether it is there and which parts of it are links.
      */
    case TimelineNotSeen

    /** The wiki has no picture of a `<timeline>`, or one whose areas do not read. The tag is shown
      * as it is written, where the wiki would draw it now or tell what is wrong with it.
      */
    case TimelineNotDrawn

    /** The source does not know the scans of the work whose index page is `index`. The `<pages>`
      * that asks for them stays as it is written.
      */
    case ScansNotKnown(index: PageTitle)

    /** A `<pages>` asks for the header of its work, `index`, by `header` or by naming no scans,
      * which this library does not make. The tag stays as it is written.
      */
    case NoScansHeader(index: PageTitle)

    /** The page has links to pages of which the source does not know whether they are of
      * disambiguation, for which a wiki with the extension Disambiguator gives links a class. Told
      * once a page, at the first of them.
      */
    case DisambiguationNotKnown

    /** Whether there is a special page `name`, or what it shows. */
    case SpecialPage(name: String)

    /** Neither `ExpansionSite.messages` nor the source knows the message `key`. The notice of an
      * error is there in MediaWiki's English then; a call that asks for the message itself is left
      * as written.
      */
    case MessageNotKnown(key: String)

    /** There is no page `title`, which `{{…}}` or `#ifexist` names. A wiki whose language has
      * variants, as Serbian in two scripts, would look for it by its name in the others too; the
      * text is as if it had found none.
      */
    case Variants(title: PageTitle)

    /** The text has `-{…}-`, one text for each way of writing the wiki's language, as Chinese and
      * Serbian have several. It stays as it is written, where the page of a wiki shows one of them.
      */
    case ScriptConversion

    /** One of the [[Limits]] was passed, by its field's name, or one of the modules of the page:
      * `luaWork`, `luaMemory`, or `luaDepth` for calls deeper in one another than there is room
      * for, where the call stays as it is written. The text has MediaWiki's notice at that place,
      * as the wiki's would, with its number written as 5000000; past `expensive`, `#ifexist` takes
      * a page for a missing one, without a notice. For a text that is not a template's and grows
      * past twenty times `includeBytes`, such as an argument, the call stays as it is written, and
      * so does one that needs a message more than `messages`, which is no limit of MediaWiki.
      * `formatting` is no limit of MediaWiki: a tag such as `<b>` that is not closed begins again
      * in every paragraph, and after 200,000 of these the rest of the page is not formatted, nor
      * that of a title of its own after 10,000. Nor are these: `formula-length`, `formula-depth`,
      * `formula-steps` and `formula-output` for a `<math>` that stays as it is written, and
      * `formulas` when a page repeats formulas until they have more than twenty times
      * `includeBytes`; a notice stands for the others then.
      */
    case OverLimit(limit: String)
