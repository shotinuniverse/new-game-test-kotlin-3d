---
name: game-shaders
description: "Изменять и проверять GLSL-шейдеры ландшафта и материалов."
---

# game-shaders

## Область и исходники

Проверяй собранный источник шейдера с общими фрагментами и версией; затем проверяй компиляцию драйвером в реальном контексте.
Шейдеры проекта используют `#version 430 compatibility`: собери итоговый источник с `common.glsl`, `shadow.glsl` и строкой версии, проверь его `glslangValidator` (или `glslang`), затем прогони `LandscapeRenderTest` на реальном OpenGL-контексте.

- `client/src/main/kotlin/game/client/LandscapeShaders.kt`
- `client/src/main/kotlin/game/client/Materials.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*LandscapeRenderTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Успешная статическая проверка отдельного фрагмента не подтверждает линковку программы драйвером.
