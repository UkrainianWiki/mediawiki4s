package ua.org.wikimedia.mediawiki4s.wikitext.math.chem

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class MachinesSpec extends AnyFlatSpec with Matchers:

  "The table of the machines" should "name only machines, patterns and actions that we have" in:
    Machines.lines.size shouldBe 1272
    val machines = Machine.values.map(one => one.key -> one).toMap
    Machines.lines.map(_.machine).toSet shouldBe machines.keySet
    Machines.lines.map(_.pattern).distinct.filter(ChemPatterns.of(_).isEmpty) shouldBe empty
    val unknown =
      for
        line <- Machines.lines
        machine <- machines.get(line.machine).toVector
        action <- line.actions
        if ChemAction.of(machine, action.name, action.option).isEmpty
      yield s"${line.machine}: ${action.name}"
    unknown.distinct shouldBe empty

  it should "have only flags that we know" in:
    Machines.lines.flatMap(_.flags).toSet shouldBe Set("revisit", "continue")

  it should "tell for each machine what is done at the start and where no state is meant" in:
    Machine.values.foreach: machine =>
      withClue(machine):
        Machines.transitions(machine, "0") should not be empty
        Machines.transitions(machine, "no such state") shouldBe
          Machines.transitions(machine, "*")
