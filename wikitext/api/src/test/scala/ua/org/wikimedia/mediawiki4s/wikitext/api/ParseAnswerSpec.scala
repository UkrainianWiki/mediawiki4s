package ua.org.wikimedia.mediawiki4s.wikitext.api

class ParseAnswerSpec extends AnswerCases("parse"):

  "action=parse" should "answer as MediaWiki does" in allAnswerAsMediaWiki(150)
