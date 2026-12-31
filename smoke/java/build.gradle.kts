// The same programs as pom.xml beside it, by Gradle; CI runs this one (CONTRIBUTING.md, "CI").
plugins {
  kotlin("jvm") version "2.4.21"
  application
}

repositories {
  maven { url = uri("target/repository") }
  mavenCentral()
}

dependencies { implementation("ua.org.wikimedia:mediawiki4s-wikitext-java:0.0.0-SMOKE") }

kotlin { compilerOptions { allWarningsAsErrors = true } }
tasks.compileJava { options.compilerArgs = listOf("-Xlint:all", "-Werror") }

application { mainClass = "smoke.Smoke" }
tasks.register<JavaExec>("runKotlin") {
  classpath = sourceSets.main.get().runtimeClasspath
  mainClass = "smoke.KotlinSmokeKt"
}
