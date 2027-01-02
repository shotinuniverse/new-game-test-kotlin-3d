"""Render pose bones as diagnostic rods; never edits the source scene."""
import math
from pathlib import Path
import sys
import bpy
sys.path.insert(0, str(Path(__file__).resolve().parent))
from studio import render

src, out = map(Path, sys.argv[sys.argv.index('--')+1:])
out.mkdir(parents=True, exist_ok=False)
bpy.ops.wm.open_mainfile(filepath=str(src), load_ui=False, use_scripts=False)
scene = bpy.context.scene
rig = next(o for o in scene.objects if o.type == 'ARMATURE')
for obj in scene.objects:
    if obj.type == 'MESH':
        obj.hide_render = True
rig.animation_data_create()
for label, action, frame in [('idle','Idle',0),('jump10','Jump',10)]:
    rig.animation_data.action = bpy.data.actions[action]
    scene.frame_set(frame)
    rods = []
    for bone in rig.pose.bones:
        a, b = rig.matrix_world @ bone.head, rig.matrix_world @ bone.tail
        direction = b-a
        if direction.length < 1e-6:
            continue
        bpy.ops.mesh.primitive_cylinder_add(vertices=8, radius=.003, depth=direction.length, location=(a+b)*.5)
        obj = bpy.context.object
        obj.rotation_euler = direction.to_track_quat('Z', 'Y').to_euler()
        rods.append(obj)
    render(scene, [[-.9,-.3,0],[.9,.3,1.7]], out,
           [(label+'-skeleton-front',0,1.22,.85,640,640),
            (label+'-skeleton-back',math.pi,1.22,.85,640,640)])
    for obj in rods:
        bpy.data.objects.remove(obj, do_unlink=True)
