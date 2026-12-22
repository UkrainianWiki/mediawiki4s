package ua.org.wikimedia.mediawiki4s.pageviews

import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*

/** One dump row read by [[SliceCounts.Row.parse]], against the parser by `split` it replaced. */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@OperationsPerInvocation(RowParseBenchmark.Rows)
@Warmup(iterations = Runs.Warmups, time = Runs.Seconds)
@Measurement(iterations = Runs.Measurements, time = Runs.Seconds)
@Fork(1)
class RowParseBenchmark:
  private val lines = DumpRows.lines(RowParseBenchmark.Rows)

  @Benchmark
  def byIndex(): Long =
    lines.foldLeft(0L)((sum, line) => sum + SliceCounts.Row.parse(line).views.total)

  @Benchmark
  def bySplit(): Long =
    lines.foldLeft(0L)((sum, line) => sum + DumpRows.splitParse(line).views.total)

object RowParseBenchmark:
  final val Rows: 100000 = 100000
