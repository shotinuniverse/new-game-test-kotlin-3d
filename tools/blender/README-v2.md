# Диагностика 3D v2

Инструменты запускаются из корня проекта в отдельном процессе Blender. Используют существующий `studio.py` и встроенные зависимости Blender. Выходной каталог должен не существовать: результаты не перезаписываются. Исходные файлы не редактируются. В Windows:

```powershell
$b = 'D:/SteamLibrary/steamapps/common/Blender/blender.exe'
$src = 'D:/git/new-game-test-kotlin-3d/notes/hero-model/final/game-ready.blend'
$out = 'D:/git/new-game-test-kotlin-3d/notes/production-v2/new-bench'
& $b -b --factory-startup --disable-autoexec --python-exit-code 1 -P tools/blender/hero_bench.py -- $src $out
& $b -b --factory-startup --disable-autoexec --python-exit-code 1 -P tools/blender/hero_full_views.py -- $src 'D:/git/new-game-test-kotlin-3d/notes/production-v2/new-full'
& $b -b --factory-startup --disable-autoexec --python-exit-code 1 -P tools/blender/rig_snapshot.py -- $src 'D:/git/new-game-test-kotlin-3d/notes/production-v2/new-rig'
& $b -b --factory-startup --disable-autoexec --python-exit-code 1 -P tools/blender/image_compare.py -- old.png new.png 'D:/git/new-game-test-kotlin-3d/notes/production-v2/new-compare'
& $b -b --factory-startup --disable-autoexec --python-exit-code 1 -P tools/blender/weapon_check.py -- input.glb 'D:/git/new-game-test-kotlin-3d/notes/production-v2/new-weapon-check'
& $b -b --factory-startup --disable-autoexec --python-exit-code 1 -P tools/blender/weapon_template.py -- 'D:/git/new-game-test-kotlin-3d/notes/production-v2/new-knife' 0.19 0.031 0.12
& $b -b --factory-startup --disable-autoexec --python-exit-code 1 -P tools/blender/mesh_diagnostics.py -- $src 'D:/git/new-game-test-kotlin-3d/notes/production-v2/new-motion' motion
& $b -b --factory-startup --disable-autoexec --python-exit-code 1 -P tools/blender/pose_library.py -- $src 'D:/git/new-game-test-kotlin-3d/notes/production-v2/new-poses'
& $b -b --factory-startup --disable-autoexec --python-exit-code 1 -P tools/blender/align_landmarks.py -- reference.png moving.png points.json 'D:/git/new-game-test-kotlin-3d/notes/production-v2/new-alignment'
```

Параметры ножа — длина и ширина клинка, длина рукояти в метрах. Заготовка имеет простые постоянные материалы, но остаётся блокингом без утверждённой геометрии и без гарантии хвата. Ось Blender +Z, Grip расположен в предполагаемом центре кулака. Проверяйте экспорт и приложение в клиенте отдельно.

Стенд сохраняет SHA, положение костей в локальных координатах рига, границы видимых объектов в мировой системе и список клипов, 42 изображения 7 кадров × 3 слоя × 2 камеры и копию сцены. Кости отдельно показаны как стержни в 2 кадрах. `hero_full_views.py` снимает те же семь фаз в полный рост. Idle 0, Jump 5/10/15, Walk 6, Sprint 5, Squat 12 — только выборка. `pose_library.py` создаёт постановочные руки 45–180°, приблизительные позы шага, приседа, верховой езды, замаха и защиты; это не игровые клипы и не проверка контакта. Матрицы поз сохраняются в JSON; `apply_staged_pose.py` применяет их только к совпадающему по SHA источнику. Скрытое под одеждой тело не может служить полным анатомическим образцом.

`mesh_diagnostics.py` в режиме `motion` измеряет отношения длин рёбер к Idle 0 и кандидаты пересечений поверхностей через BVH в нескольких кадрах. Замкнутый объект, полностью содержащийся внутри другого, может не пересечь его поверхность; скрытая кожа, смежные грани и ограниченная выборка также ограничивают выводы. Режим `sections` отключает маску только в памяти и подходит к конкретному `realistic-03/prototype.blend`; каждый контур получает признак замкнутости. Сечения не распознают анатомические ориентиры и не дают автоматических обхватов текущего героя. В обоих режимах запускаются контрольные геометрические примеры.

`align_landmarks.py` принимает JSON вида `{"points":[{"name":"neck","reference":[320,150],"moving":[310,155]}, ...]}` с минимум двумя разными парными точками. Выход — наложение и остатки по точкам; само совпадение отмеченных человеком точек не исправляет разную позу, перспективу или оптику. Личные фотографии не копируйте в Git.

`image_compare.py` выдаёт пару, усиленную карту разницы ×8 и приблизительное пересечение масок силуэта: фон берётся из верхнего левого пикселя, порог 0,04 в декодированном пространстве. Фон и тени могут исказить маску; всё это не является измерением точности анатомии. Workbench может не показывать различия текстур. Для регрессий материалов нужен рендер с одинаковым освещением и проверка в клиенте.

`shoulder_trial.py` — воспроизводимый эксперимент для исходной версии героя, а не общая операция ремонта: в диапазоне мировых координат X/Z усредняет веса соседей на 20%, ограничивает четыре влияния и сохраняет сумму. В другой геометрии выбранная зона может означать другое место. Не применять к игровым ресурсам без диагностики и приёмки.
