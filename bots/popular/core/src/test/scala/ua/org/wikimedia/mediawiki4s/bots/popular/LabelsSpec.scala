package ua.org.wikimedia.mediawiki4s.bots.popular

import org.scalatest.flatspec.AnyFlatSpec
import ua.org.wikimedia.mediawiki4s.bots.MessagesBehaviours

class LabelsSpec extends AnyFlatSpec with MessagesBehaviours:

  // The Wikipedia of a language is named in words where English has the wiki's address.
  "The files of texts" should behave like filesOfTexts(
    classOf[Label],
    Labels.Languages,
    Label.values.toVector,
    inWords = Set(Label.WikipediaCardTitle)
  )
