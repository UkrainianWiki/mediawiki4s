package ua.org.wikimedia.mediawiki4s.bots.publicdomain

import ua.org.wikimedia.mediawiki4s.bots.MessageValue.{Number, Text}
import ua.org.wikimedia.mediawiki4s.bots.{MessageKey, MessageValue, Messages}

/** A text of the outputs, by its key in the files of texts, and what it is filled with. A year is
  * given as a text, so that it is written as it stands.
  */
enum Label(val key: String, val values: MessageValue*) extends MessageKey:
  case ColumnNumber extends Label("publicdomain-column-number")
  case ColumnAuthor extends Label("publicdomain-column-author")
  case ColumnYears extends Label("publicdomain-column-years")
  case ColumnOccupations extends Label("publicdomain-column-occupations")
  case ColumnBasis extends Label("publicdomain-column-basis")
  case ColumnWorks extends Label("publicdomain-column-works")
  case ColumnWikisource extends Label("publicdomain-column-wikisource")
  case ColumnCommons extends Label("publicdomain-column-commons")
  case ColumnSitelinks extends Label("publicdomain-column-sitelinks")
  case ColumnViews extends Label("publicdomain-column-views")
  case ColumnNotes extends Label("publicdomain-column-notes")
  case ColumnStatus extends Label("publicdomain-column-status")
  case ColumnReasons extends Label("publicdomain-column-reasons")
  case ColumnDied extends Label("publicdomain-column-died")
  case ColumnFree extends Label("publicdomain-column-free")
  case ColumnSources extends Label("publicdomain-column-sources")
  case ColumnLinks extends Label("publicdomain-column-links")
  case ListIntro extends Label("publicdomain-list-intro", Number, Text)
  case ListOrder extends Label("publicdomain-list-order", Text)
  case ReviewIntro extends Label("publicdomain-review-intro", Text)
  case NoteGroup extends Label("publicdomain-note-group")
  case LawName extends Label("publicdomain-law-name")
  case CitePart2 extends Label("publicdomain-cite-part-2")
  case CitePart6 extends Label("publicdomain-cite-part-6")
  case LawPart2 extends Label("publicdomain-law-part-2")
  case LawPart6 extends Label("publicdomain-law-part-6")
  case BasisDeath extends Label("publicdomain-basis-death", Text)
  case BasisRehabilitation extends Label("publicdomain-basis-rehabilitation", Text)
  case NoteFilms extends Label("publicdomain-note-films")
  case NoteTranslations extends Label("publicdomain-note-translations")
  case NotePerformer extends Label("publicdomain-note-performer")
  case NoteRehabilitatedInLife extends Label("publicdomain-note-rehabilitated-in-life", Text)
  case StatusListed extends Label("publicdomain-status-listed")
  case StatusReview extends Label("publicdomain-status-review")
  case StatusOtherYear extends Label("publicdomain-status-other-year", Text)
  case StatusExcluded extends Label("publicdomain-status-excluded", Text)
  case ReasonNoDeathDate extends Label("publicdomain-reason-no-death-date")
  case ReasonVagueDeathDate extends Label("publicdomain-reason-vague-death-date")
  case ReasonDeathDatesDisagree extends Label("publicdomain-reason-death-dates-disagree", Text)
  case ReasonRehabilitationUnsourced
      extends Label("publicdomain-reason-rehabilitation-unsourced", Text)
  case ReasonRehabilitationsDisagree
      extends Label("publicdomain-reason-rehabilitations-disagree", Text)
  case ReasonRehabilitatedAfterDeathUnknown
      extends Label("publicdomain-reason-rehabilitated-after-death-unknown")
  case ReasonNoItem extends Label("publicdomain-reason-no-item")
  case ReasonUnconfirmed extends Label("publicdomain-reason-unconfirmed")
  case ReasonNotRead extends Label("publicdomain-reason-not-read")
  case SourceDiedCategory extends Label("publicdomain-source-died-category", Text)
  case SourceWikidataDump extends Label("publicdomain-source-wikidata-dump", Text, Text, Text)
  case TieArticle extends Label("publicdomain-tie-article")
  case TieBorn extends Label("publicdomain-tie-born")
  case TieDied extends Label("publicdomain-tie-died")
  case TieCitizen extends Label("publicdomain-tie-citizen")
  case TieLanguage extends Label("publicdomain-tie-language")
  case SourcePosthumouslyRehabilitated
      extends Label("publicdomain-source-posthumously-rehabilitated")
  case SourceWikisource extends Label("publicdomain-source-wikisource", Text, Text)
  case SourceHint extends Label("publicdomain-source-hint", Text, Text)
  case SourceDecided extends Label("publicdomain-source-decided")
  case DecisionDied extends Label("publicdomain-decision-died", Text, Text)
  case DecisionRehabilitated extends Label("publicdomain-decision-rehabilitated", Text, Text)
  case DecisionInclude extends Label("publicdomain-decision-include", Text)
  case LinkItem extends Label("publicdomain-link-item")
  case LinkArticle extends Label("publicdomain-link-article")
  case LinkWikisource extends Label("publicdomain-link-wikisource")
  case LinkCommons extends Label("publicdomain-link-commons")
  case LinkEsu extends Label("publicdomain-link-esu")
  case LinkVue extends Label("publicdomain-link-vue")
  case LinkOpenList extends Label("publicdomain-link-open-list")
  case PressTitle extends Label("publicdomain-press-title", Text)
  case PressLawHeading extends Label("publicdomain-press-law-heading")
  case PressLawMeaning extends Label("publicdomain-press-law-meaning", Text, Text)
  case PressListHeading extends Label("publicdomain-press-list-heading")
  case PressListIntro extends Label("publicdomain-press-list-intro", Text)
  case PressLife extends Label("publicdomain-press-life", Text, Text)
  case PressDeath extends Label("publicdomain-press-death", Text)
  case PressOccupations extends Label("publicdomain-press-occupations", Text)
  case PressBasisDeath extends Label("publicdomain-press-basis-death", Text, Text)
  case PressBasisRehabilitation extends Label("publicdomain-press-basis-rehabilitation", Text, Text)
  case PressWorks extends Label("publicdomain-press-works", Text)
  case PressNote extends Label("publicdomain-press-note", Text)
  case PressLinks extends Label("publicdomain-press-links", Text)
  case PressCheckHeading extends Label("publicdomain-press-check-heading")
  case PressCheckIntro extends Label("publicdomain-press-check-intro")
  case PressCheckReasons extends Label("publicdomain-press-check-reasons", Text)
  case PressCheckDied extends Label("publicdomain-press-check-died", Text)
  case PressNone extends Label("publicdomain-press-none")
  case LinkSource extends Label("publicdomain-link-source")
  case CommonsUndelete extends Label("publicdomain-commons-undelete", Text)
  case CommonsPanorama extends Label("publicdomain-commons-panorama")
  case CommonsUnread extends Label("publicdomain-commons-unread")
  case CommonsBuilding extends Label("publicdomain-commons-building")
  case CommonsUs extends Label("publicdomain-commons-us", Text)

object Label:

  /** The languages that have a file, `i18n/{language}.json` in the bot's resources. */
  val Languages: Vector[String] = Vector(Messages.English, "uk")

  /** The bot's texts in `language`, English for a language without a file and for a text that a
    * file lacks.
    */
  def texts(language: String): Messages =
    Messages.load(
      classOf[Label],
      if Languages.contains(language) then language else Messages.English
    )
