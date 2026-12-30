package ua.org.wikimedia.mediawiki4s.modules

/** A bare [[ModuleMeta]] for specs that need only a path, name and group. */
private[mediawiki4s] object ModuleMetaTesting:

  def meta(path: String, name: String, group: ModuleGroup): ModuleMeta =
    ModuleMeta(
      path,
      name,
      "",
      group,
      "Example",
      generator = false,
      mustBePosted = false,
      readRights = false,
      writeRights = false,
      deprecated = false,
      dynamicParameters = false,
      tokenType = None,
      parameters = Vector.empty
    )

  /** A `meta=` module at `path`, named by the part after the last `+`. */
  def meta(path: String): ModuleMeta = meta(path, path.split('+').last, ModuleGroup.Meta)
