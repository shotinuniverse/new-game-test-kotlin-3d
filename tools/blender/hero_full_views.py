"""Full-height fixed views of existing animation samples; not procedural poses."""
import hashlib
import json
import math
from pathlib import Path
import sys
import bpy
sys.path.insert(0, str(Path(__file__).resolve().parent))
from studio import render

src, out = map(Path, sys.argv[sys.argv.index('--')+1:])
src = src.resolve()
out.mkdir(parents=True, exist_ok=False)
sha = hashlib.sha256(src.read_bytes()).hexdigest()
bpy.ops.wm.open_mainfile(filepath=str(src), load_ui=False, use_scripts=False)
scene = bpy.context.scene
rig = next(o for o in scene.objects if o.type == 'ARMATURE')
rig.animation_data_create()
samples = [('idle','Idle',0), ('jump05','Jump',5), ('jump10','Jump',10),
           ('jump15','Jump',15), ('walk06','Walk',6), ('sprint05','Sprint',5),
           ('squat12','Squat',12)]
for label, action, frame in samples:
    rig.animation_data.action = bpy.data.actions[action]
    scene.frame_set(frame)
    render(scene, [[-1,-.5,-.1],[1,.5,1.8]], out,
           [(label+'-front',0,.85,2.5,640,800),
            (label+'-back',math.pi,.85,2.5,640,800)])
if hashlib.sha256(src.read_bytes()).hexdigest() != sha:
    raise RuntimeError('Input changed')
(out/'report.json').write_text(json.dumps({'source':str(src),'sha256':sha,'samples':samples,
    'camera':'orthographic, centre z=.85, scale=2.5, 640x800, front/back',
    'limitations':['Samples only','No ride, weapon, A/T or specified arm-angle poses',
                   'Workbench, not game render']}, indent=2), encoding='utf-8')
