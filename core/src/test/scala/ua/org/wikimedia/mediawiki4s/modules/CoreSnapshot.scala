package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.model.ModuleInfo
import ua.org.wikimedia.mediawiki4s.testkit.Fixtures
import upickle.default.read

/** A recorded snapshot set (`snapshots/{set}/`), read from the test classpath. */
class SetSnapshot(val set: String):

  private lazy val manifest: ujson.Value = ujson.read(Fixtures.load(s"/$set", "manifest"))

  /** The paths the manifest lists. */
  lazy val paths: Vector[String] = manifest("modules").arr.map(_.str).toVector

  /** Whether the set recorded help with its modules (the manifest's `help`). */
  lazy val hasHelp: Boolean = manifest.obj.get("help").exists(_.bool)

  /** The help of the module with this path (`/{set}/help/{path}.json`), as the snapshot records it.
    */
  def help(path: String): ujson.Value = ujson.read(Fixtures.load(s"/$set/help", path))

  /** The module with this path, as the snapshot records it. */
  def info(path: String): ModuleInfo = read[ModuleInfo](Fixtures.load(s"/$set/modules", path))

  /** The paths a generator writes a class for: neither internal nor a format. */
  lazy val generatedPaths: Vector[String] =
    paths.filter { p =>
      val i = info(p)
      !i.internal && !i.group.contains("format")
    }

/** The recorded core snapshot (`snapshots/core/`), read from the test classpath. */
object CoreSnapshot extends SetSnapshot("core")
