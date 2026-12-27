---
name: game-opengl
description: "Работать с контекстом OpenGL, ресурсами и циклом кадра клиента."
---

# game-opengl

## Область и исходники

Управляй ресурсами только в потоке текущего контекста; освобождай их до его уничтожения. Клиент требует OpenGL 4.3 (профиль совместимости) и GLSL 4.30 compatibility.

- `client/src/main/kotlin/game/client/GameWindow.kt`
- `client/src/test/kotlin/game/client/LandscapeRenderTest.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*LandscapeRenderTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Ресурс остался связан со старым контекстом после пересоздания окна.
