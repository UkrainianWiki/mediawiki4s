package ua.org.wikimedia.mediawiki4s.oracle.scan

import java.nio.file.Files
import java.nio.file.Path

/** The scan's JSON as it is written under `target/version-scan/`: the keys of every object sorted,
  * indented by 2, with a final newline, so that two runs that find the same give equal files.
  */
object ScanJson:

  private val Indent = 2

  /** The value with the keys of every object sorted, at any depth. */
  def sorted(value: ujson.Value): ujson.Value = value match
    case ujson.Obj(fields) =>
      ujson.Obj.from(fields.toVector.sortBy((key, _) => key).map((key, v) => key -> sorted(v)))
    case ujson.Arr(items) => ujson.Arr.from(items.map(sorted))
    case other            => other

  def render(value: ujson.Value): String = ujson.write(sorted(value), indent = Indent) + "\n"

  /** Writes [[render]] of the value to the file, making its folder. */
  def write(file: Path, value: ujson.Value): Unit =
    Files.createDirectories(file.toAbsolutePath.getParent)
    Files.writeString(file, render(value))
