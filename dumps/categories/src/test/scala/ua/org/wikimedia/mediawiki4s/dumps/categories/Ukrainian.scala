package ua.org.wikimedia.mediawiki4s.dumps.categories

import ua.org.wikimedia.mediawiki4s.dumps.categories.RatingNames.{Kind, Level, Weight}
import ua.org.wikimedia.mediawiki4s.record.{Importance, Quality}

/** How the Ukrainian Wikipedia names the categories of its rated articles. */
object Ukrainian:

  val Names: RatingNames = RatingNames(
    project = "проєкту",
    kinds = Vector(
      Kind(Some(Quality("Вибрана стаття", 0)), "Вибрані статті"),
      Kind(Some(Quality("Вибраний список", 1)), "Вибрані списки"),
      Kind(Some(Quality("Добра стаття", 2)), "Добрі статті"),
      Kind(None, "Статті"),
      Kind(Some(Quality("Список", 7)), "Списки")
    ),
    levels = Vector(
      Level(Some(Quality("I", 3)), "I рівня"),
      Level(Some(Quality("II", 4)), "II рівня"),
      Level(Some(Quality("III", 5)), "III рівня"),
      Level(Some(Quality("IV", 6)), "IV рівня"),
      Level(None, "невідомого рівня")
    ),
    importances = Vector(
      Weight(Some(Importance("найвища", 0)), "найвищої важливості"),
      Weight(Some(Importance("висока", 1)), "високої важливості"),
      Weight(Some(Importance("середня", 2)), "середньої важливості"),
      Weight(Some(Importance("низька", 3)), "низької важливості"),
      Weight(None, "невідомої важливості")
    )
  )
