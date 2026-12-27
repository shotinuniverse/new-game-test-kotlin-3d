---
name: game-level-design
description: "Проектировать расположение мест и маршруты в игровом мире."
---

# game-level-design

## Область и исходники

Прочитай notes/common_concept.md и профильные заметки, отдели предложения от решений. Проверяй проходы и обзор с реальных позиций, а не только на плане.

- `client/src/main/kotlin/game/client/TownRenderer.kt`
- `shared/src/main/kotlin/game/shared/Terrain.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :shared:test --tests '*WorldCollisionTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Место визуально доступно, но его перекрывает серверная коллизия.

