package ua.org.wikimedia.mediawiki4s.wikisource

import ua.org.wikimedia.mediawiki4s.modules.BindingSupport
import ua.org.wikimedia.mediawiki4s.query.FieldReader

/** What the bindings of the pack share. */
private[wikisource] object WikisourceReaders:

  /** A level by its number; a number that is no level's fails. */
  given FieldReader[PageLevel] = BindingSupport.wholeInt.map { number =>
    PageLevel
      .ofNumber(number)
      .getOrElse(throw IllegalArgumentException(s"$number is not the number of a page's level"))
  }
