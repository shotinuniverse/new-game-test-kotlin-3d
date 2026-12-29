"""Import a GLB, measure mesh bounds and render fixed orthographic front/side views."""
import hashlib
import json
import math
from pathlib import Path
import sys
import time
import bpy
import numpy as np
sys.path.insert(0, str(Path(__file__).resolve().parent))
from studio import bounds, render

src, out = map(Path, sys.argv[sys.argv.index('--')+1:])
src, out = src.resolve(), out.resolve()
out.mkdir(parents=True, exist_ok=False)
start = time.monotonic()
sha = hashlib.sha256(src.read_bytes()).hexdigest()
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=str(src))
scene = bpy.context.scene
graph = bpy.context.evaluated_depsgraph_get()
meshes = [o for o in scene.objects if o.type == 'MESH' and len(o.data.vertices)]
if not meshes:
    raise ValueError('No mesh in GLB')
boxes = np.array([bounds(o, graph) for o in meshes])
box = [boxes[:,0,:].min(0).tolist(), boxes[:,1,:].max(0).tolist()]
views = [('front', 0, .15, .6, 640, 640), ('side', math.pi/2, .15, .6, 640, 640)]
render(scene, [[-.3,-.3,-.15],[.3,.3,.45]], out, views)
report = {'source': str(src), 'sha256': sha, 'bounds': box,
          'size': (np.array(box[1])-box[0]).tolist(), 'meshes': len(meshes),
          'vertices': sum(len(o.data.vertices) for o in meshes),
          'triangles': sum(len(p.vertices)-2 for o in meshes for p in o.data.polygons),
          'grip_nodes': [o.name for o in scene.objects if o.name.startswith('Grip')],
          'camera': 'fixed ortho 0.6, centre z=0.15, 640x640; front and side',
          'seconds': round(time.monotonic()-start, 3),
          'warning': 'GLB import only; no hand fitting, client render or material acceptance'}
(out/'report.json').write_text(json.dumps(report, indent=2), encoding='utf-8')
