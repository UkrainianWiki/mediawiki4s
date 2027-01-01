package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*

/** What a setting of the rules file means, for a reader who has never seen the file. */
private[metrics] object RuleText:

  /** What the rule decides. */
  def of(rule: RuleName, labels: Messages): Option[String] = rule match
    case RuleName.PhotoPerson => Some(labels(Label.PhotoPerson))
    case RuleName.New         => Some(labels(Label.NewRuleName))
    case RuleName.Improved    => Some(labels(Label.ImprovedRuleName))
    case RuleName.Tagged      => Some(labels(Label.TaggedRuleName))
    case RuleName.Year        => Some(labels(Label.YearRuleName))
    // The section on retention says it where it hides a group.
    case RuleName.SmallGroup => None
    case RuleName.Named      => None

  /** What the rule's `value`, as the rules file writes it, says; `None` when it is none of it. */
  def of(rule: RuleName, value: String, labels: Messages): Option[String] = rule match
    case RuleName.PhotoPerson =>
      PhotoPerson.of(value).map {
        case PhotoPerson.Uploader => labels(Label.Uploader)
        case PhotoPerson.Author   => labels(Label.Author)
      }
    case RuleName.New =>
      def days(n: Int, none: Label, some: Label) =
        if n == 0 then labels(none) else labels(some, n)
      NewRule.of(value).map {
        case NewRule.Wiki(n)          => days(n, Label.NewOnWiki, Label.NewOnWikiDays)
        case NewRule.Global(n)        => days(n, Label.NewGlobally, Label.NewGloballyDays)
        case NewRule.NoEditsBefore(n) => days(n, Label.NoEdits, Label.NoEditsDays)
      }
    case RuleName.Improved =>
      ImprovedRule.of(value).map {
        case ImprovedRule.Added(bytes) => labels(Label.Added, bytes)
        case ImprovedRule.Net(bytes)   => labels(Label.Net, bytes)
        case ImprovedRule.Edits(n)     => labels(Label.Edits, n)
      }
    case RuleName.Tagged =>
      TaggedRule.of(value).map {
        case TaggedRule.Tag    => labels(Label.AnyTagged)
        case TaggedRule.Source => labels(Label.WithSource)
      }
    case RuleName.Year =>
      YearRule.of(value).map {
        case YearRule.End   => labels(Label.YearOfEnd)
        case YearRule.Start => labels(Label.YearOfStart)
        case YearRule.Days  => labels(Label.YearByDays)
      }
    case RuleName.SmallGroup | RuleName.Named => None
