---
name: game-3d-assets
description: "Планировать, проверять и интегрировать трёхмерные игровые модели."
---

# game-3d-assets

## Область и исходники

Прочитай notes/common_concept.md и профильные заметки. Для Blender используй существующий blender MCP после проверки соединения; проверяй масштаб, ориентацию, скелет и игровой рендер.

- `client/src/main/kotlin/game/client/GlbLoader.kt`
- `client/src/test/kotlin/game/client/GlbLoaderTest.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*GlbLoaderTest' --tests '*GlbAnimationTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Модель импортируется, но масштаб или ориентация в клиенте неверны.

