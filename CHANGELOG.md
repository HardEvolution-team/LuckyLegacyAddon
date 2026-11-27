# Changelog

## 1.1.2
### Changed
- Performance: uses ArchaicLib 1.40.0 FastRandom instead of java.util.Random, plus the 1.40.0 cached block-state / allocation-free legacy world calls. Requires ArchaicLib 1.40.0+.

## 1.1.1
### Performance
- Legacy custom potions: fast path for entities without active effects (much less per-tick work with many mobs loaded).
