package ua.org.wikimedia.mediawiki4s.bots.metrics

/** What a setting of the rules file means, for a reader who has never seen the file. */
private[metrics] object RuleText:

  /** What the rule decides. */
  def of(rule: RuleName, labels: Labels): Option[String] = rule match
    case RuleName.PhotoPerson => Some(labels(Label.PhotoPerson))
    case RuleName.New         => Some(labels(Label.NewRuleName))
    case RuleName.Improved    => Some(labels(Label.ImprovedRuleName))
    // It hides small groups of the retention, which the report does not have.
    case RuleName.SmallGroup => None

  /** What the rule's `value`, as the rules file writes it, says; `None` when it is none of it. */
  def of(rule: RuleName, value: String, labels: Labels): Option[String] = rule match
    case RuleName.PhotoPerson =>
      PhotoPerson.of(value).map {
        case PhotoPerson.Uploader => labels(Label.Uploader)
        case PhotoPerson.Author   => labels(Label.Author)
      }
    case RuleName.New =>
      def days(n: Int, none: Label, some: Label) =
        if n == 0 then labels(none) else labels(some, "n" -> n.toString)
      NewRule.of(value).map {
        case NewRule.Wiki(n)          => days(n, Label.NewOnWiki, Label.NewOnWikiDays)
        case NewRule.Global(n)        => days(n, Label.NewGlobally, Label.NewGloballyDays)
        case NewRule.NoEditsBefore(n) => days(n, Label.NoEdits, Label.NoEditsDays)
      }
    case RuleName.Improved =>
      ImprovedRule.of(value).map {
        case ImprovedRule.Added(bytes) => labels(Label.Added, "n" -> bytes.toString)
        case ImprovedRule.Net(bytes)   => labels(Label.Net, "n" -> bytes.toString)
        case ImprovedRule.Edits(n)     => labels(Label.Edits, "n" -> n.toString)
      }
    case RuleName.SmallGroup => None
