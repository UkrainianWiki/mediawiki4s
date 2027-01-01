package ua.org.wikimedia.mediawiki4s.bots.metrics

import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{RunEvent, RunStage, RunUnit, StepAt}

/** The events of activities that are counted for the year alone, by their ids. */
object YearEvents:

  def StageBegun(stage: RunStage, inTurn: Vector[Vector[String]]): RunEvent =
    RunEvent.StageBegun(stage, units(inTurn))

  def InTurn(groups: Vector[Vector[String]]): RunEvent = RunEvent.InTurn(units(groups))

  def ActivityBegun(id: String): RunEvent = RunEvent.ActivityBegun(RunUnit.ofYear(id))

  def ActivitySteps(id: String, steps: Vector[StepAt]): RunEvent =
    RunEvent.ActivitySteps(RunUnit.ofYear(id), steps)

  def PutOff(id: String): RunEvent = RunEvent.PutOff(RunUnit.ofYear(id))

  def Resumed(id: String): RunEvent = RunEvent.Resumed(RunUnit.ofYear(id))

  private def units(groups: Vector[Vector[String]]): Vector[Vector[RunUnit]] =
    groups.map(_.map(RunUnit.ofYear))
