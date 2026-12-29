"""One conservative experimental smoothing pass on a COPY, not a production fix."""
import hashlib
import json
from pathlib import Path
import sys

import bpy


def sha(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()


src, dest = map(Path, sys.argv[sys.argv.index('--') + 1:])
src, dest = src.resolve(), dest.resolve()
if not src.is_file() or dest.exists() or src == dest:
    raise ValueError('Use existing input and a new, separate blend file')
dest.parent.mkdir(parents=True, exist_ok=True)
original = sha(src)
bpy.ops.wm.open_mainfile(filepath=str(src), load_ui=False, use_scripts=False)
obj = bpy.context.scene.objects['Undershirt']
mesh = obj.data
neighbors = [[] for _ in mesh.vertices]
for e in mesh.edges:
    a, b = e.vertices
    neighbors[a].append(b)
    neighbors[b].append(a)
weights = [{g.group: g.weight for g in v.groups} for v in mesh.vertices]
changes = []
for v in mesh.vertices:
    co = obj.matrix_world @ v.co
    if not (.10 <= abs(co.x) <= .25 and 1.30 <= co.z <= 1.46 and neighbors[v.index]):
        continue
    old = weights[v.index]
    groups = set(old)
    for i in neighbors[v.index]:
        groups.update(weights[i])
    new = {g: .8*old.get(g, 0.0) + .2*sum(weights[i].get(g, 0.0)
            for i in neighbors[v.index])/len(neighbors[v.index]) for g in groups}
    # Limit influence count to match GLB skinning, normalise, then preserve total.
    new = dict(sorted(new.items(), key=lambda item: item[1], reverse=True)[:4])
    total, old_total = sum(new.values()), sum(old.values())
    if total <= 0 or old_total <= 0:
        continue
    new = {g: value * old_total / total for g, value in new.items()}
    changes.append((v.index, old, new))
for index, old, new in changes:
    for group in old:
        obj.vertex_groups[group].remove([index])
    for group, value in new.items():
        if value > 1e-8:
            obj.vertex_groups[group].add([index], value, 'REPLACE')
bpy.ops.wm.save_as_mainfile(filepath=str(dest), copy=True)
if sha(src) != original:
    raise RuntimeError('Source changed')
report = {'source': str(src), 'source_sha256': original, 'candidate': str(dest),
          'candidate_sha256': sha(dest), 'changed_vertices': len(changes),
          'max_weight_change': max((abs(new.get(g, 0)-old.get(g, 0))
             for _, old, new in changes for g in set(old) | set(new)), default=0),
          'region_world': {'abs_x': [.10, .25], 'z': [1.30, 1.46]},
          'method': 'one 20% neighbor average pass, max four groups, preserve weight sum',
          'status': 'unapproved experiment; inspect in poses and game before use'}
dest.with_suffix('.json').write_text(json.dumps(report, indent=2), encoding='utf-8')
