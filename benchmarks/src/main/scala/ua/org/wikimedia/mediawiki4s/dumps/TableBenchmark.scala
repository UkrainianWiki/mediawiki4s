package ua.org.wikimedia.mediawiki4s.dumps

import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit

import org.openjdk.jmh.annotations.*
import ua.org.wikimedia.mediawiki4s.dumps.tables.CategoryLinksTable
import ua.org.wikimedia.mediawiki4s.pageviews.Runs

/** One row of a `categorylinks` dump read by its columns, three of the seven, one after another and
  * folded on two threads. The text is in memory and not packed, so unpacking is not in the times.
  * It makes only three of a fold's blocks, which two threads cannot share evenly, so a whole table
  * gains more from the second one.
  */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@OperationsPerInvocation(TableBenchmark.Rows)
@Warmup(iterations = Runs.Warmups, time = Runs.Seconds)
@Measurement(iterations = Runs.Measurements, time = Runs.Seconds)
@Fork(1)
class TableBenchmark:
  import CategoryLinksTable.{`type`, from, targetId}

  private val text = CategoryLinksText.bytes(TableBenchmark.Rows)
  private val dump = TableFile(() => ByteArrayInputStream(text))
  private val fields = from ++ `type` ++ targetId

  @Benchmark
  def foreach(): Long =
    // The sum that `fold` makes, so that the two do the same with each row.
    var sum = 0L // scalafix:ok DisableSyntax.var
    dump.foreach(CategoryLinksTable)(fields) { row =>
      sum += row.from.value + row.`type`.ordinal + row.targetId.value
    }: Unit
    sum

  @Benchmark
  def fold(): Long =
    dump.fold(CategoryLinksTable, TableBenchmark.Threads)(fields)(0L)(
      (sum, row) => sum + row.from.value + row.`type`.ordinal + row.targetId.value,
      _ + _
    )

object TableBenchmark:
  final val Rows: 100000 = 100000
  private val Threads = 2
