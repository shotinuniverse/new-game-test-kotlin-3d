# Проба футболки

После объявления функции из SKILL.md выполни одну команду.

```powershell
Invoke-GameModelStudio -Model hero -Mode cloth -Frames 10
```

Обрабатывается Undershirt со стандартными координатами сцены 02. Контактная копия тела без MASK. Фиксируются границы, плечи, отделка, планка и заправка. После расчёта позиции переносятся в отдельную статическую drape.blend, исходный файл проверяется по SHA. Это не симуляция движения. Сравнение comparison.png показывает слева исходник, справа результат.

В report.json смотри trial. inside_before и inside_after считают вершины базовой сетки футболки более чем на 1 мм за поверхностью тела по ближайшей нормали. Это приближение. Не сравнивай напрямую с garment, который стреляет лучами от тела к одежде. Проверь визуально грудь, бока, подмышки, швы. Не принимай по одной метрике. Окантовка и пуговицы отдельно не симулируются.

## Внешние навыки

Пути из doctor. Встроенный Python запускает установленный blender-core. Пример для этой машины из корня проекта.

```powershell
$env:BLENDER_EXE='D:/SteamLibrary/steamapps/common/Blender/blender.exe'
$py='D:/SteamLibrary/steamapps/common/Blender/5.3/python/bin/python.exe'
$run="$HOME/.agents/skills/blender-core/scripts/run_in_blender.py"
$scene=(Resolve-Path notes/hero-model/realistic-02/prototype.blend).Path
& $py $run --blend $scene --tool garment -- --body 'Realistic Male | lean noble study' --check Undershirt --frames 1
```

Выбирай только нужный инструмент. env_report — окружение, rig_check — веса, texel_density — плотность UV, sculpt_ops — только на копии с отдельным --save, check_export — повторный импорт. Смотри pass и warnings, поле ok подтверждает выполнение команды. Инструменты установлены локально, основной скрипт от них независим.
