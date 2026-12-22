package ua.org.wikimedia.mediawiki4s.pageviews

import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

/** A year's tally taking one more file (a merge of a large table and a day's), and a day's table
  * made from pages in no order, as the counts of a file are.
  */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = Runs.Warmups, time = Runs.Seconds)
@Measurement(iterations = Runs.Measurements, time = Runs.Seconds)
@Fork(1)
class PageTableBenchmark:
  import PageTableBenchmark.*

  private val year = PageTable(DumpRows.pages(YearPages, IdsBelow, YearSeed))
  private val dayPages = DumpRows.pages(DayPages, IdsBelow, DaySeed)
  private val day = PageTable(dayPages)

  @Benchmark
  def mergeDay(): PageTable = year.merge(day)

  @Benchmark
  def buildDay(): PageTable = PageTable(dayPages)

  @Benchmark
  def rankYear(): Int = year.mostViewed.size

object PageTableBenchmark:
  private val YearPages = 1_000_000
  private val DayPages = 400_000
  private val IdsBelow = 1_500_000
  private val YearSeed = 1L
  private val DaySeed = 2L
