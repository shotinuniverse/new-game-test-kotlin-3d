---
name: game-model-production
description: Проверять и сравнивать 3D-модели игры в Blender, снимать превью, диагностировать риг и посадку одежды, проводить статическую пробу Cloth.
---

# Производство моделей

Работай из корня проекта. Прочитай AGENTS.md и профильную заметку. Этап задаёт человек. Без автозапуска других агентов. Паспорта — [models.json](../../../tools/blender/models.json). Папка notes локальная. Если в worktree нет сцены, через git worktree list найди основную копию и передай абсолютный путь через -Source.

## Быстрый старт

В PowerShell определи команду один раз. Параметр ExecutionPolicy действует только в процессе запуска проверенного локального скрипта.

```powershell
function Invoke-GameModelStudio { powershell.exe -NoProfile -ExecutionPolicy Bypass -File ./tools/blender/run.ps1 @args }
Invoke-GameModelStudio -Mode doctor
Invoke-GameModelStudio -Model hero -Mode quick
```

- doctor показывает пути, Blender, встроенный Python, наличие моделей и инструментов. При другом расположении задай BLENDER_EXE. Не ищи PIL, системный Python и пути заново.
- inspect выдаёт report.json без рендера. quick даёт два кадра. full оставь для сдачи. Каждый запуск создаёт отдельный каталог notes/production и blender.log. При ошибке прочитай конец лога. Проверяй warnings и итоговую картинку даже при коде 0.
- Для новой версии укажи -Source путь к копии .blend или .glb с теми же именами. Новый тип добавь в models.json и ValidateSet в run.ps1. Запиши происхождение, права, масштаб, ориентир, версию и ожидаемые узлы. Не копируй требования чужого рига.
- Перед правкой выбери три видимых критерия. Сохрани эталон и его SHA из отчёта. На итерацию открывай общий вид и проблемную зону. Сравнивай в одинаковой камере. Для двух готовых PNG одинакового размера используй команду ниже, указав путь к Blender из doctor. Слева исходник. Не переснимай исходник без изменения камеры.
  
```powershell
& $env:BLENDER_EXE -b --factory-startup --disable-autoexec --python-exit-code 1 -P tools/blender/compare.py -- old.png new.png pair.png
```

## Профили

- hero — статическая примерка Realistic 02. Контроль связных частей, ширины пояса и перекрытия по высоте. Для одежды см. [пробу ткани](cloth.md). Ориентиры — notes/hero-underwear-turnaround.png и notes/hero-model/fit-sketch-v3.png. Сначала пропорции по character-artist, затем швы и материалы. Профиль `hero_rig` указывает на финальную 48-костную сцену в `notes/hero-model/final/game-ready.blend` (с `spineMid` и `chestUpper`); `hero` — статическая примерка без рига.
- cat — inspect проверяет CatRig и высоту самой низкой точки видимой сетки в начале, середине и конце каждого клипа. Это выборка, контакт конкретных лап проверяй отдельно. Метод из notes/check_cat.py.
- horse и black — проверяй Seat и масштаб в HorseModel.kt. Bounds и anchors в координатах Blender до игрового масштаба. Камера по Object_121. При импорте возможно растяжение сбруи Object_115. Для седла проверяй игровой HorseModelRenderTest и узел ReinGrip. Не переноси старые замеры из notes/hero-model/v05/horse_seat_diag.py на другую версию.
- Workbench показывает форму. Материалы, движения и итоговую посадку подтверждай в клиенте. Для GLB см. [game-3d-assets](../game-3d-assets/SKILL.md).

## Сдача

Покажи сравнение, замечания и путь к редактируемой копии. Запиши время до первого кадра, общее время, количество сборок и открытых картинок. Сравнивай стоимость только по фактическому биллингу одинаковых задач. Остановись на приёмке этапа. Не заменяй игровые файлы пробными сценами.
