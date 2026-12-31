package ua.org.wikimedia.mediawiki4s.wikitext.math.chem

import ua.org.wikimedia.mediawiki4s.wikitext.math.{Commands, SmallJson}

/** What reads a kind of text: chemistry, a number before a formula, the text above a letter. */
private[math] enum Machine(val key: String):
  case Compound extends Machine("ce")
  case Amount extends Machine("a")
  case Letters extends Machine("o")
  case Words extends Machine("text")
  case Below extends Machine("pq")
  case Above extends Machine("bd")
  case Oxidation extends Machine("oxidation")
  case Tex extends Machine("tex-math")
  case TightTex extends Machine("tex-math tight")
  case Decimal extends Machine("9,9")
  case Unit extends Machine("pu")
  case UnitPart extends Machine("pu-2")
  case UnitNumber extends Machine("pu-9,9")

/** What a machine does where `pattern` is found.
  *
  * @param next
  *   the state after it, when it changes
  * @param isRevisit
  *   whether what is found is read again
  * @param isContinued
  *   whether the patterns after this one are tried at the same place
  */
final private[math] case class Transition(
    pattern: ChemPattern,
    actions: Vector[ChemAction],
    next: Option[String],
    isRevisit: Boolean,
    isContinued: Boolean
)

/** The state machines of mhchem as the extension Math has them, from its table `chemistry.tsv`. */
private[math] object Machines:

  /** A line of the table. */
  final case class Line(
      machine: String,
      state: String,
      pattern: String,
      actions: Vector[(name: String, option: Option[SmallJson])],
      next: String,
      flags: Set[String]
  )

  /** What `machine` tries in `state`, in this order. */
  def transitions(machine: Machine, state: String): Vector[Transition] =
    val states = all(machine)
    states.getOrElse(state, states(AnyState))

  lazy val lines: Vector[Line] =
    Commands.resource("chemistry.tsv").linesIterator.map(lineOf).toVector

  private def lineOf(line: String): Line =
    line.split("\t", -1) match
      case Array(machine, state, pattern, actions, next, flags) =>
        Line(
          machine,
          state,
          pattern,
          actionsOf(SmallJson.read(actions)),
          next,
          flags.split(' ').filter(_.nonEmpty).toSet
        )
      case _ => wrong(line)

  private def actionsOf(json: SmallJson): Vector[(name: String, option: Option[SmallJson])] =
    json match
      case SmallJson.Items(values) =>
        values.map:
          case SmallJson.Items(SmallJson.Text(name) +: option) =>
            (name = name, option = option.headOption)
          case other => wrong(other.toString)
      case other => wrong(other.toString)

  private def wrong(what: String): Nothing =
    throw IllegalStateException(s"not a line of the machines of chemistry: $what")

  private lazy val all: Map[Machine, Map[String, Vector[Transition]]] =
    val byMachine = lines.groupBy(_.machine)
    Machine.values
      .map: machine =>
        val states = byMachine(machine.key)
          .groupMap(_.state): line =>
            Transition(
              ChemPatterns(line.pattern),
              line.actions.map: action =>
                ChemAction.of(machine, action.name, action.option).getOrElse(wrong(action.name)),
              Option(line.next).filter(_.nonEmpty),
              isRevisit = line.flags("revisit"),
              isContinued = line.flags("continue")
            )
        machine -> states
      .toMap

  private val AnyState = "*"
