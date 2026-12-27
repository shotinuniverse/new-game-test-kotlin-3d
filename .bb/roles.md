# Роли разработки игры

Человек управляет этапами. Профиль выбирают в BB до начала работы. Навык сам модель не меняет. OpenCode исключён. Новые назначения сверяй через `bb provider models <provider> --json`. Не подменяй отсутствующую модель без согласия человека.

| Роль | Провайдер BB | ID модели | Effort |
|---|---|---|---|
| [Главный агент](skills/game-lead/SKILL.md) | `codex` | `gpt-6.2-sol` | medium |
| [Архитектор](skills/game-architect/SKILL.md) | `codex` | `gpt-6.3-astra` | low |
| [Разработчик графики](skills/game-graphics/SKILL.md) | `acp-grok` | `grok-4.7` | medium |
| [Разработчик механик](skills/game-mechanics/SKILL.md) | `acp-grok` | `composer-2.5` | default |
| [Художник](skills/game-artist/SKILL.md) | `codex` | `gpt-6-luna` | low |
| [План 3D-дизайна](skills/game-design-planner/SKILL.md) | `codex` | `gpt-6.3-astra` | low |
| [Реализация 3D-дизайна](skills/game-designer/SKILL.md) | `codex` | `gpt-6.1-terra` | medium |
| [Тестировщик](skills/game-tester/SKILL.md) | `codex` | `gpt-6.1-terra` | medium |
| [Код-ревьюер](skills/game-code-reviewer/SKILL.md) | `codex` | `gpt-6.3-astra` | low |
| [Архитектурный ревьюер](skills/game-arch-reviewer/SKILL.md) | `acp-deepseek-dsh` | `["deepseek-official","deepseek-flash"]` | low |

Codex использует `codex`, Grok Build — `acp-grok`, DeepSeek Harness — `acp-deepseek-dsh`. Для Composer 2.5 default означает отсутствие параметра --reasoning-level.

## Применимость технических навыков

Загружай навыки из таблицы по затронутому аспекту. При работе с кэшируемыми данными применяй game-postgres и game-redis вместе. Ревьюеры остаются в режиме только чтения; человек выбирает и запускает роли.

| Роль | Навыки по задаче |
|---|---|
| [game-architect](skills/game-architect/SKILL.md) | [game-architecture](skills/game-architecture/SKILL.md), [game-network](skills/game-network/SKILL.md), [game-persistence](skills/game-persistence/SKILL.md), [game-postgres](skills/game-postgres/SKILL.md), [game-redis](skills/game-redis/SKILL.md) |
| [game-arch-reviewer](skills/game-arch-reviewer/SKILL.md) | [game-architecture](skills/game-architecture/SKILL.md), [game-network](skills/game-network/SKILL.md), [game-persistence](skills/game-persistence/SKILL.md), [game-postgres](skills/game-postgres/SKILL.md), [game-redis](skills/game-redis/SKILL.md) |
| [game-graphics](skills/game-graphics/SKILL.md) | [game-opengl](skills/game-opengl/SKILL.md), [game-shaders](skills/game-shaders/SKILL.md), [game-optimization](skills/game-optimization/SKILL.md), [game-memory](skills/game-memory/SKILL.md), [game-lighting](skills/game-lighting/SKILL.md), [game-materials](skills/game-materials/SKILL.md), [game-vfx](skills/game-vfx/SKILL.md), [game-terrain](skills/game-terrain/SKILL.md), [game-world-generation](skills/game-world-generation/SKILL.md), [game-animation](skills/game-animation/SKILL.md), [game-visual-testing](skills/game-visual-testing/SKILL.md), [game-benchmark](skills/game-benchmark/SKILL.md) |
| [game-mechanics](skills/game-mechanics/SKILL.md) | [game-combat](skills/game-combat/SKILL.md), [game-ai](skills/game-ai/SKILL.md), [game-items](skills/game-items/SKILL.md), [game-network](skills/game-network/SKILL.md), [game-persistence](skills/game-persistence/SKILL.md), [game-audio](skills/game-audio/SKILL.md), [game-postgres](skills/game-postgres/SKILL.md), [game-redis](skills/game-redis/SKILL.md) |
| [game-artist](skills/game-artist/SKILL.md) | [game-art-direction](skills/game-art-direction/SKILL.md), [game-interface](skills/game-interface/SKILL.md), [game-lore](skills/game-lore/SKILL.md), [game-3d-assets](skills/game-3d-assets/SKILL.md) |
| [game-design-planner](skills/game-design-planner/SKILL.md) | [game-art-direction](skills/game-art-direction/SKILL.md), [game-interface](skills/game-interface/SKILL.md), [game-lore](skills/game-lore/SKILL.md), [game-3d-assets](skills/game-3d-assets/SKILL.md), [game-level-design](skills/game-level-design/SKILL.md) |
| [game-designer](skills/game-designer/SKILL.md) | [game-art-direction](skills/game-art-direction/SKILL.md), [game-interface](skills/game-interface/SKILL.md), [game-lore](skills/game-lore/SKILL.md), [game-3d-assets](skills/game-3d-assets/SKILL.md), [game-animation](skills/game-animation/SKILL.md), [game-materials](skills/game-materials/SKILL.md) |
| [game-tester](skills/game-tester/SKILL.md) | [game-visual-testing](skills/game-visual-testing/SKILL.md), [game-benchmark](skills/game-benchmark/SKILL.md), [game-playtesting](skills/game-playtesting/SKILL.md), [game-optimization](skills/game-optimization/SKILL.md), [game-memory](skills/game-memory/SKILL.md) |
| [game-code-reviewer](skills/game-code-reviewer/SKILL.md) | [game-architecture](skills/game-architecture/SKILL.md), [game-network](skills/game-network/SKILL.md), [game-persistence](skills/game-persistence/SKILL.md), [game-postgres](skills/game-postgres/SKILL.md), [game-redis](skills/game-redis/SKILL.md) |

### Сценарии ручной проверки выбора

- «Каталог магазина устарел после изменения данных»: game-mechanics; game-items, game-postgres и game-redis; результат — проверены первичный источник, Redis и shopCache процесса.
- «После изменения освещения кадр отличается от эталона»: game-tester; game-visual-testing, game-benchmark и при необходимости game-lighting; результат — сопоставимые кадры, условия и воспроизводимое описание отличия.
- «Предложи два прототипа объекта для мира»: game-design-planner; game-art-direction, game-lore, game-3d-assets и game-level-design; результат — два варианта и план моделирования для выбора человеком, без автоматической передачи на реализацию.

## Ручные этапы

Главный агент помогает принять решение. Архитектор определяет устройство решения и план работ. Например, механик определяет расход патрона и попадание, разработчик графики показывает вспышку и дым. Grok работает с кодом графики и проверяет рендер. Генерация изображений и моделирование остаются у Codex.

Художник выполняет самостоятельные запросы на эскизы. Для 3D человек запрашивает game-design-planner, получает два макета, выбирает вариант и сам поручает game-designer реализацию. Автоматического перехода к моделированию нет.

## Запуск ревью

По прямой просьбе провести ревью выбери game-code-reviewer для кода или game-arch-reviewer для архитектуры. Общее «сделай ревью» текущего diff означает код-ревью. Если запрошены оба, выполни два независимых разбора. Обсуждение правил запуска не является запросом ревью.

Если текущий тред уже назначен исполнителем соответствующего ревью с нужным профилем, выполни его здесь без повторного запуска. В остальных случаях родитель запускает ровно одного дочернего исполнителя на каждый запрошенный вид через BB CLI. Используй тот же checkout с незакоммиченными изменениями. Из `bb status --json` возьми проект и окружение. Передай через UTF-8 файл вне Git исходный запрос, границы проверки, базу сравнения, текст соответствующей карточки и указание «Ты назначенный ревьюер. Только чтение. Не запускай других агентов». Подставь значения из таблицы, включая полный ID DeepSeek одной строкой с сохранением внутренних кавычек.

```text
bb thread spawn --project <projectId> --environment <environmentId> --parent-self --parent-notifications auto --provider <provider> --model <model> --reasoning-level low --prompt-file <file> --json
```

На Windows для JSON-идентификатора используй передачу массива аргументов без повторного разбора командной оболочкой. Проверь профиль запущенного треда. Дождись результата и верни замечания человеку. При недоступности профиля сообщи о препятствии. Не запускай исправления, публикацию или дальнейшие этапы. Ограничение на запись задаётся инструкцией роли, отдельной песочницы здесь нет.
