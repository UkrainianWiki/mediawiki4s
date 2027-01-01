package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import org.scalatest.flatspec.AnyFlatSpec
import ua.org.wikimedia.mediawiki4s.bots.MessagesBehaviours

class LabelsSpec extends AnyFlatSpec with MessagesBehaviours:

  "The files of texts" should behave like filesOfTexts(
    classOf[Label],
    Label.Languages,
    Label.values.toVector
  )
