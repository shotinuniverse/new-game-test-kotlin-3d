---
name: game-animation
description: "Работать со скелетом, позами и анимацией моделей."
---

# game-animation

## Область и исходники

Для затронутой анимации прочитай соответствующие заметки notes/; проверь интерполяцию, веса, позу и фактический кадр. Управляй буферами в GL-контексте.

- `client/src/main/kotlin/game/client/GlbAnimation.kt`
- `client/src/main/kotlin/game/client/GlbSkinning.kt`

## Проверка

Из корня репозитория с JDK 21 и Gradle Wrapper:

```powershell
.\gradlew.bat :client:test --tests '*GlbAnimationTest' --tests '*GlbSkinningTest'
```

Проверь фактический итог теста, отсутствие пропусков и относящийся к задаче результат. Inspector MCP (`game-inspector`) и Profiler MCP (`game-profiler`) проверены через BB на отдельной dev-копии: они работают только с изолированными сессиями, а неподдерживаемые команды мира явно возвращают `supported: false`.

Типичный сбой: Корректная поза CPU расходится с GPU skinning или с пропорциями модели.

