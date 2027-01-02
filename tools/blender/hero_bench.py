"""Reproducible, isolated character diagnostic. Blender --python hero_bench.py -- SOURCE OUT.

Frames are samples, not a replacement for the game animator or an anatomical scan.
"""
import hashlib
import json
import math
import sys
import time
from pathlib import Path

import bpy
from mathutils import Vector
import numpy as np

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from studio import bounds, render


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    source, out = map(Path, sys.argv[sys.argv.index('--') + 1:])
    source, out = source.resolve(), out.resolve()
    if not source.is_file() or out == source.parent or out == source:
        raise ValueError('Use an existing source and a separate output directory')
    out.mkdir(parents=True, exist_ok=False)
    before = digest(source)
    started = time.monotonic()
    bpy.ops.wm.open_mainfile(filepath=str(source), load_ui=False, use_scripts=False)
    scene = bpy.context.scene
    rig = next(o for o in scene.objects if o.type == 'ARMATURE')
    body = scene.objects['HeroBody']
    shirt = scene.objects['Undershirt']
    if not rig.data.bones or not body.data.vertices or not shirt.data.vertices:
        raise ValueError('Missing required anatomy, garment or skeleton')
    actions = {a.name: [float(x) for x in a.frame_range] for a in bpy.data.actions}
    bone_data = {b.name: {'head': list(b.head_local), 'tail': list(b.tail_local)}
                 for b in rig.data.bones}
    start_frame = scene.frame_current
    rig.animation_data_create().action = bpy.data.actions.get('Idle')
    scene.frame_set(0)
    graph = bpy.context.evaluated_depsgraph_get()
    measurements = {}
    for obj in (body, shirt, scene.objects['High waist'], scene.objects['Drawers']):
        box = bounds(obj, graph)
        measurements[obj.name] = {'min': box[0].tolist(), 'max': box[1].tolist(),
                                  'size': (box[1] - box[0]).tolist(),
                                  'vertices': len(obj.data.vertices),
                                  'polygons': len(obj.data.polygons)}
    # Fixed frame and orthographic camera are identical for every layer and candidate.
    box = [[-.9, -.3, 0.0], [.9, .3, 1.70]]
    visible = {o.name: o.hide_render for o in scene.objects if o.type == 'MESH'}
    garment = {'Undershirt', 'Collar', 'Sleeve hems', 'Placket', 'Button shirt', 'Button shirt.001'}
    samples = [('idle', 'Idle', 0), ('jump05', 'Jump', 5), ('jump10', 'Jump', 10),
               ('jump15', 'Jump', 15), ('walk06', 'Walk', 6),
               ('sprint05', 'Sprint', 5), ('squat12', 'Squat', 12)]
    first_image = None
    for label, action, frame in samples:
        if action not in bpy.data.actions:
            raise ValueError('Missing action: ' + action)
        rig.animation_data.action = bpy.data.actions[action]
        scene.frame_set(frame)
        for layer in ('body', 'shirt', 'full'):
            for name, hidden in visible.items():
                obj = scene.objects[name]
                obj.hide_render = hidden or (layer == 'body' and name != body.name) or (layer == 'shirt' and name not in garment)
            views = [(f'{label}-{layer}-front', 0, 1.22, .85, 640, 640),
                     (f'{label}-{layer}-back', math.pi, 1.22, .85, 640, 640)]
            render(scene, box, out, views)
            if first_image is None:
                first_image = round(time.monotonic() - started, 3)
    for name, hidden in visible.items():
        scene.objects[name].hide_render = hidden
    rig.animation_data.action = bpy.data.actions['Idle']
    scene.frame_set(0)
    # Store diagnostic copy with its rig and actions intact; never touch input.
    bpy.ops.wm.save_as_mainfile(filepath=str(out / 'bench.blend'), copy=True)
    if digest(source) != before:
        raise RuntimeError('Input changed')
    report = {'source': str(source), 'sha256': before, 'blender': bpy.app.version_string,
              'units': 'scene units; world-aligned bounding boxes', 'pose': 'Idle frame 0',
              'source_frame': start_frame, 'bone_count': len(bone_data), 'bones_local': bone_data,
              'actions': actions, 'measurements': measurements, 'samples': samples,
              'camera': {'type': 'orthographic', 'center_z': 1.22, 'scale': .85,
                         'pixels': [640, 640], 'views': ['front', 'back']},
              'first_image_seconds': first_image, 'seconds': round(time.monotonic()-started, 3),
              'limitations': ['No ride, weapon, A/T or arm-angle poses generated',
                              'Body is masked under clothes; not full anatomy',
                              'Workbench is not a game render', 'No continuous collision test']}
    (out/'report.json').write_text(json.dumps(report, indent=2), encoding='utf-8')


if __name__ == '__main__':
    main()
