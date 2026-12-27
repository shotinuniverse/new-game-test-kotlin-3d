---
name: game-terrain
description: "Изменять чанки, поверхность, воду и их отображение."
---

# game-terrain

## Область и исходники

Сверяй генерацию поверхности с общей геометрией и коллизиями; фиксируй границы чанков и бюджет компиляции.

- `client/src/main/kotlin/game/client/Chunk.kt`
- `shared/src/main/kotlin/game/shared/Terrain.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*LandscapeRenderTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Появляются швы на границе чанков или визуальная поверхность расходится с коллизией.

