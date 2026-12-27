---
name: game-materials
description: "Изменять материалы и их шейдерное представление."
---

# game-materials

## Область и исходники

Сверь согласованность параметров материалов с источниками света и ресурсами контекста. Для художественных решений учитывай эпоху и материалы из notes/common_concept.md.

- `client/src/main/kotlin/game/client/Materials.kt`
- `client/src/main/kotlin/game/client/LandscapeShaders.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*LandscapeRenderTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Материал проходит числовые тесты, но выглядит неверно при другом освещении.

