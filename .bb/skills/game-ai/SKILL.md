---
name: game-ai
description: "Изменять поведение NPC и навигацию существ."
---

# game-ai

## Область и исходники

Проверяй поведение на стороне симуляции, препятствия и обновление снимка клиента. Сверяй фактические возможности с заметками мира.

- `server/src/main/kotlin/game/server/world/CreepSystem.kt`
- `shared/src/main/kotlin/game/shared/CreepNavigation.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :shared:test --tests '*CreepNavigationTest' :server:test --tests '*GameNpcExchangeTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: NPC виден на клиенте, но его авторитетное положение или путь не обновляются.

