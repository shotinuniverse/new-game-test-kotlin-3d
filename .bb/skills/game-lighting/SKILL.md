---
name: game-lighting
description: "Менять освещение, тени и суточный цикл графики."
---

# game-lighting

## Область и исходники

Сверь положение солнца, погоду и ночные источники. Работай с GPU в потоке контекста и сравни одинаковую сцену днём и ночью.

- `client/src/main/kotlin/game/client/SunMap.kt`
- `client/src/main/kotlin/game/client/StreetLighting.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*ShadowRenderTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Потеря карты теней при пересоздании контекста или различное время снимков.

