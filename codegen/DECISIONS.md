# Decisions and known gaps of the generator

A new decision or gap goes here.

## Known gaps

- A set's registry (`ModuleRegistry.modules`) and examples (`ModuleRegistryExamples.all`) are each one initialiser, which a set of a few thousand modules would need split.
- Regeneration must run on the JDK major CI uses (Temurin 21): the generator escapes characters by the JDK's Unicode tables, so another major can render different files, which the `generated` job refuses.
