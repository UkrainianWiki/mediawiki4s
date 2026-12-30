package ua.org.wikimedia.mediawiki4s

import ua.org.wikimedia.mediawiki4s.testkit.Fixtures

object TestFixtures {
  def loadFixture(directory: String, name: String): String = Fixtures.load(directory, name)
}
