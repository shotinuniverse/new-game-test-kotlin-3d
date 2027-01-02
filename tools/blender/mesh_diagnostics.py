"""Sections, edge strain and surface intersections with explicit limitations.

Usage: Blender -P mesh_diagnostics.py -- SOURCE OUT MODE
MODE=sections uses the unmasked 03 body; MODE=motion uses game-ready body/shirt.
No output is written to a source scene. All measurements are in world units.
"""
import hashlib
import json
import math
import sys
from pathlib import Path
import bpy
import bmesh
import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree


def evaluated(obj):
    ev = obj.evaluated_get(bpy.context.evaluated_depsgraph_get())
    mesh = ev.to_mesh()
    coords = [ev.matrix_world @ v.co for v in mesh.vertices]
    faces = [tuple(p.vertices) for p in mesh.polygons]
    edges = [tuple(e.vertices) for e in mesh.edges]
    ev.to_mesh_clear()
    return coords, faces, edges


def section(coords, faces, z):
    bm = bmesh.new()
    verts = [bm.verts.new(v) for v in coords]
    for face in faces:
        try:
            bm.faces.new([verts[i] for i in face])
        except ValueError:
            pass
    bm.normal_update()
    result = bmesh.ops.bisect_plane(bm, geom=list(bm.verts)+list(bm.edges)+list(bm.faces),
                                    dist=1e-7, plane_co=(0,0,z), plane_no=(0,0,1),
                                    clear_inner=False, clear_outer=False)
    cut = [e for e in result['geom_cut'] if isinstance(e, bmesh.types.BMEdge)]
    components = []
    remaining = set(cut)
    while remaining:
        todo = [remaining.pop()]
        group = []
        while todo:
            e = todo.pop()
            group.append(e)
            for v in e.verts:
                for neighbor in v.link_edges:
                    if neighbor in remaining:
                        remaining.remove(neighbor)
                        todo.append(neighbor)
        degree = {}
        for e in group:
            for v in e.verts:
                degree[v] = degree.get(v,0)+1
        perimeter = sum(e.calc_length() for e in group)
        center = sum((v.co for v in degree), Vector()) / len(degree)
        components.append({'closed':all(d == 2 for d in degree.values()),
                           'vertices':len(degree), 'length':perimeter,
                           'center':[float(center.x),float(center.y)],
                           'segments':[[[float(v.co.x),float(v.co.y)] for v in e.verts] for e in group]})
    bm.free()
    return sorted(components,key=lambda x:x['length'],reverse=True)


def bvh(coords, faces):
    return BVHTree.FromPolygons(coords, faces, all_triangles=False, epsilon=0.0)


def check_primitives():
    # Cross section of a unit cube is exactly four, and an open sheet stays open.
    v=[Vector(x) for x in [(0,0,0),(1,0,0),(1,1,0),(0,1,0),
                           (0,0,1),(1,0,1),(1,1,1),(0,1,1)]]
    f=[(0,1,2,3),(4,7,6,5),(0,4,5,1),(1,5,6,2),(2,6,7,3),(3,7,4,0)]
    c=section(v,f,.5)
    assert len(c)==1 and c[0]['closed'] and abs(c[0]['length']-4)<1e-6
    s=section(v,[f[2]],.5)
    assert len(s)==1 and not s[0]['closed']
    tri=[Vector(x) for x in [(-1,-1,0),(1,-1,0),(0,1,0)]]
    crossing=[Vector(x) for x in [(0,-.5,-1),(0,-.5,1),(0,.5,0)]]
    distant=[p+Vector((0,0,4)) for p in crossing]
    assert len(bvh(tri,[(0,1,2)]).overlap(bvh(crossing,[(0,1,2)]))) > 0
    assert not bvh(tri,[(0,1,2)]).overlap(bvh(distant,[(0,1,2)]))
    return {'cube_perimeter':4,'open_section_detected':True,
            'crossing_triangles_detected':True,'separated_triangles_detected':True}


def edge_ratios(base, current, edges):
    a=np.array([v[:] for v in base]); b=np.array([v[:] for v in current]); e=np.array(edges)
    ref=np.linalg.norm(a[e[:,0]]-a[e[:,1]],axis=1)
    now=np.linalg.norm(b[e[:,0]]-b[e[:,1]],axis=1)
    valid=ref>1e-8
    ratio=now[valid]/ref[valid]
    large=ref>.001
    ratios_all=np.zeros_like(ref)
    ratios_all[valid]=now[valid]/ref[valid]
    indices=np.argsort(ratios_all)[-10:][::-1]
    return {'edges_total':len(edges),'excluded_near_zero':int((~valid).sum()),
            'min':float(ratio.min()),'max':float(ratio.max()),
            'p01':float(np.percentile(ratio,1)),'p99':float(np.percentile(ratio,99)),
            'over_1_5':int((ratio>1.5).sum()),'under_0_5':int((ratio<.5).sum()),
            'edges_over_1mm':int(large.sum()),
            'p99_over_1mm':float(np.percentile(ratios_all[large],99)),
            'worst':[{'vertices':e[i].tolist(),'ratio':float(ratios_all[i]),
                      'base_length':float(ref[i]),'base_center':((a[e[i,0]]+a[e[i,1]])*.5).tolist()}
                     for i in indices]}


def main():
    source, out, mode=sys.argv[sys.argv.index('--')+1:]
    source,out=Path(source).resolve(),Path(out).resolve()
    out.mkdir(parents=True,exist_ok=False)
    sha=hashlib.sha256(source.read_bytes()).hexdigest()
    controls=check_primitives()
    bpy.ops.wm.open_mainfile(filepath=str(source),load_ui=False,use_scripts=False)
    scene=bpy.context.scene
    report={'source':str(source),'sha256':sha,'controls':controls,'mode':mode,
            'units':'world units; report does not assert physical metres'}
    if mode=='sections':
        obj=scene.objects['Realistic Male | lean noble study']
        disabled=[]
        for m in obj.modifiers:
            if m.type=='MASK':
                disabled.append(m.name); m.show_viewport=False
        bpy.context.view_layer.update()
        coords,faces,edges=evaluated(obj)
        report['disabled_mask_modifiers']=disabled
        report['mesh']={'name':obj.name,'vertices':len(coords),'faces':len(faces)}
        report['sections']={str(z):section(coords,faces,z) for z in [.60,.75,.85,.95,1.05,1.15,1.25,1.35]}
        report['limitations']=['03 body is earlier than 48-bone game-ready; not current anatomical measurements',
            'planes are world Z samples, not anatomically labelled landmarks',
            'closed sections are geometric contour lengths; arms can merge with torso',
            'open or multiple loops invalidate an automatic single circumference']
    elif mode=='motion':
        body,shirt=scene.objects['HeroBody'],scene.objects['Undershirt']
        rig=next(o for o in scene.objects if o.type=='ARMATURE')
        rig.animation_data_create().action=bpy.data.actions['Idle']; scene.frame_set(0)
        base,faces,edges=evaluated(shirt)
        samples=[('Idle',0),('Jump',0),('Jump',5),('Jump',10),('Jump',15),('Jump',20),('Walk',6),('Sprint',5),('Squat',12)]
        rows=[]
        for action,frame in samples:
            rig.animation_data.action=bpy.data.actions[action]; scene.frame_set(frame)
            a,af,_=evaluated(body); b,bf,be=evaluated(shirt)
            if len(b)!=len(base) or be!=edges:
                raise RuntimeError('Evaluated shirt topology changed')
            pairs=bvh(a,af).overlap(bvh(b,bf))
            rows.append({'action':action,'frame':frame,'surface_face_overlap_pairs':len(pairs),
                         'body_faces_with_overlap':len({p[0] for p in pairs}),
                         'shirt_faces_with_overlap':len({p[1] for p in pairs}),
                         'edge_length_ratio_vs_idle0':edge_ratios(base,b,edges)})
        report['samples']=rows
        report['limitations']=['body mesh is masked, so zero pairs is not proof of no intersections',
            'BVH overlap detects surface crossing candidates, not all volume containment or near contact',
            'sampled frames only; edges compare evaluated topology to Idle 0, not rest or fabric stress',
            'threshold counts are diagnostics, not quality thresholds']
    else:
        raise ValueError('mode must be sections or motion')
    if hashlib.sha256(source.read_bytes()).hexdigest()!=sha:
        raise RuntimeError('source changed')
    (out/'report.json').write_text(json.dumps(report,indent=2),encoding='utf-8')


if __name__=='__main__':
    main()
