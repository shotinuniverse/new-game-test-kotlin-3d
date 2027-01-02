"""Summarize candidate full-body meshes without changing source scenes."""
import hashlib
import json
import sys
from pathlib import Path
import bpy

out = Path(sys.argv[sys.argv.index('--')+1])
sources = [Path(x) for x in sys.argv[sys.argv.index('--')+2:]]
if out.exists():
    raise FileExistsError(out)
reports = []
for source in sources:
    bpy.ops.wm.open_mainfile(filepath=str(source), load_ui=False, use_scripts=False)
    entries = []
    for o in bpy.context.scene.objects:
        if o.type != 'MESH':
            continue
        entries.append({'name':o.name,'vertices':len(o.data.vertices),'polygons':len(o.data.polygons),
            'modifiers':[(m.name,m.type,m.show_viewport,m.show_render) for m in o.modifiers],
            'matrix_world':[list(row) for row in o.matrix_world],
            'hidden':o.hide_render, 'groups':[g.name for g in o.vertex_groups]})
    reports.append({'source':str(source),'sha256':hashlib.sha256(source.read_bytes()).hexdigest(),
                    'meshes':entries})
out.write_text(json.dumps(reports,indent=2),encoding='utf-8')
