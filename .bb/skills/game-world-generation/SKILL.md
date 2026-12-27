---
name: game-world-generation
description: "Менять детерминированную генерацию и размещение мира."
---

# game-world-generation

## Область и исходники

Фиксируй координаты и параметры генерации; сопоставляй серверные коллизии и клиентское представление. Не считай желаемую генерацию из заметок реализованной.

- `shared/src/main/kotlin/game/shared/Terrain.kt`
- `client/src/main/kotlin/game/client/Vegetation.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :shared:test --tests '*WorldCollisionTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Разное размещение объектов между клиентом и правилами коллизий.

