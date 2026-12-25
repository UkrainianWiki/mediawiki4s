package ua.org.wikimedia.mediawiki4s.bots.popular.ui

/** The page's steps, each a tab: the `id` of its section and its `title`. */
enum Step(val id: String, val title: String):
  case Run extends Step("run", "1 Run")
  case Progress extends Step("progress", "2 Progress")
  case Review extends Step("review", "3 Review")
  case Cards extends Step("cards", "4 Cards")
  case Write extends Step("write", "5 Write")
  case Publish extends Step("publish", "6 Publish")
