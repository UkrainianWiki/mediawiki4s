package ua.org.wikimedia.mediawiki4s.bots.popular.ui

/** The page's steps, each a tab: the `id` of its section and its `title`. */
enum Step(val id: String, val title: String):
  case Run extends Step("run", "Run")
  case Progress extends Step("progress", "Progress")
  case Review extends Step("review", "Review")
  case Cards extends Step("cards", "Cards")
  case Write extends Step("write", "Write")
  case Publish extends Step("publish", "Publish")

  /** Its place among the steps, from 1. */
  def number: Int = ordinal + 1
