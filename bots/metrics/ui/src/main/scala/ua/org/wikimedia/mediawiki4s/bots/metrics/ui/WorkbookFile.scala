package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.Reason
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.{Sheet, Workbook, WorkbookError}

/** The workbooks of a project's folder, as they are read. */
private[ui] object WorkbookFile:

  /** As much as is taken of a workbook that a site gives. */
  private val MostBytes = 10_485_760

  /** The sheets of the workbook `name`, or why there are none. */
  def sheets(project: ProjectFolder, name: String): Either[ReadProblemView, Vector[Sheet]] =
    for
      bytes <- project
        .workbookBytes(name, MostBytes + 1)
        .toRight(ReadProblemView.ofReason(ReadProblemView.Workbook, Reason.Gone))
      _ <- Either.cond(bytes.length <= MostBytes, (), ReadProblemView.of(WorkbookError.TooBig))
      sheets <- Workbook.read(bytes).left.map(ReadProblemView.of)
    yield sheets
