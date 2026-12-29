"""Parametric low-detail knife blockout for experiments, dimensions in metres.

Blender --python weapon_template.py -- output-directory blade-length blade-width handle-length
Produces an editable scene and GLB with simple factors, not an approved game asset.
"""
import json
import math
import sys
import time
from pathlib import Path
import bpy

out = Path(sys.argv[sys.argv.index('--')+1]).resolve()
blade_length, blade_width, handle_length = map(float, sys.argv[sys.argv.index('--')+2:])
if not (0.04 <= blade_length <= .5 and .01 <= blade_width <= .12 and .05 <= handle_length <= .25):
    raise ValueError('Dimensions outside blockout range')
out.mkdir(parents=True, exist_ok=False)
start = time.monotonic()
bpy.ops.wm.read_factory_settings(use_empty=True)

# Long axis +Z, origin at assumed centre of fist; no claim of actual hand fit.
half = handle_length / 2
z0, z1 = half, half + blade_length
w, t = blade_width / 2, .0025
vertices = [(-w, 0, z0), (w, 0, z0), (-w*.92, 0, z1-blade_length*.23),
            (w*.65, 0, z1-blade_length*.23), (0, 0, z1),
            (0, -t, z0), (0, t, z0), (0, -t, z1-blade_length*.23),
            (0, t, z1-blade_length*.23)]
faces = [(0,5,7,2), (5,1,3,7), (2,7,4), (7,3,4),
         (6,0,2,8), (1,6,8,3), (8,2,4), (3,8,4), (0,6,1,5)]
mesh = bpy.data.meshes.new('blade'); mesh.from_pydata(vertices, [], faces); mesh.update()
blade = bpy.data.objects.new('Blade', mesh); bpy.context.scene.collection.objects.link(blade)
bpy.ops.mesh.primitive_uv_sphere_add(segments=24, ring_count=12, location=(0,0,0))
handle = bpy.context.object; handle.name = 'Handle'; handle.scale = (blade_width*.35, .009, half)
bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
def material(name, color, metallic, roughness):
    mat=bpy.data.materials.new(name); mat.use_nodes=True
    mat.diffuse_color=(*color,1)
    principled=mat.node_tree.nodes.get('Principled BSDF')
    principled.inputs['Base Color'].default_value=(*color,1)
    principled.inputs['Metallic'].default_value=metallic
    principled.inputs['Roughness'].default_value=roughness
    return mat

blade.data.materials.append(material('Blockout worn steel',(.28,.30,.32),.8,.43))
handle.data.materials.append(material('Blockout dark wood',(.105,.046,.018),0,.7))
grip = bpy.data.objects.new('Grip', None); bpy.context.scene.collection.objects.link(grip)
bpy.ops.wm.save_as_mainfile(filepath=str(out/'knife-blockout.blend'))
bpy.ops.export_scene.gltf(filepath=str(out/'knife-blockout.glb'), export_format='GLB')
report = {'blade_length_m': blade_length, 'blade_width_m': blade_width,
          'handle_length_m': handle_length, 'total_length_m': blade_length+handle_length,
          'assumed_grip_center': [0, 0, 0], 'axis_blender': '+Z',
          'materials': {'blade':'constant worn-steel factors','handle':'constant dark-wood factors'},
          'status': 'experimental blockout with simple materials; fit and client not verified',
          'seconds': round(time.monotonic()-start, 3)}
(out/'report.json').write_text(json.dumps(report, indent=2), encoding='utf-8')
