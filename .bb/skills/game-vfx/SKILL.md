---
name: game-vfx
description: "Разрабатывать погодные и боевые визуальные эффекты."
---

# game-vfx

## Область и исходники

Проверяй состояние эффекта отдельно от его изображения, смешивание и очистку GPU-ресурсов. Сверяй атмосферу с notes/common_concept.md.

- `client/src/main/kotlin/game/client/PowderSmoke.kt`
- `client/src/main/kotlin/game/client/RainRenderer.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*PowderSmokeTest' --tests '*PowderSmokeRenderTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Кадр без одинакового времени эффекта не подходит для сравнения.

