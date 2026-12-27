---
name: game-optimization
description: "Измерять и оптимизировать CPU и графический проход игры."
---

# game-optimization

## Область и исходники

Зафиксируй сценарий, разрешение, GPU, драйвер, VSync и ревизию до и после. LandscapeRenderTest измеряет проход без swap и сети; не сравнивай его напрямую с полным клиентом.

- `client/src/test/kotlin/game/client/LandscapeRenderTest.kt`
- `client/src/main/kotlin/game/client/RenderQuality.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*FrameCostTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

## Profiler MCP (проверено через BB)

Используй `start`/`stop`/`summary`/`compare` Profiler для повторяемых 30-секундных замеров: стационарная сцена и движение через границу чанков. Для накладных расходов сравнивай запись с профилированием и базовый FPS без него; в отчёте фиксируй ревизию, грязность рабочей копии, GPU, драйвер, разрешение, VSync, камеру и сцену.

Типичный сбой: Сравнение разных камер или прогрева ошибочно принимается за ускорение.

