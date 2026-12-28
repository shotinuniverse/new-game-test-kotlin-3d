"""Static A/B test. Run only from studio.py in a background process."""
import bpy
import bmesh
import numpy as np
from mathutils.bvhtree import BVHTree


def simulate(scene, cfg, out, frames):
    body = scene.objects[cfg['body']]
    top = scene.objects[cfg['shirt']]
    if top.matrix_world.is_negative or not top.matrix_world.is_identity:
        raise ValueError("Apply shirt transforms on a copy before simulation")
    # Use the complete collision surface, including the masked waist.
    proxy = body.copy()
    scene.collection.objects.link(proxy)
    proxy.hide_render = True
    for mod in list(proxy.modifiers):
        if mod.type == 'MASK':
            proxy.modifiers.remove(mod)
    bpy.context.view_layer.update()
    tree = BVHTree.FromObject(proxy, bpy.context.evaluated_depsgraph_get())
    proxy.modifiers.new('Contact', 'COLLISION')
    proxy.collision.thickness_outer = .003
    mesh = top.data
    bm = bmesh.new()
    bm.from_mesh(mesh)
    border = {v.index for v in bm.verts if v.is_boundary}
    bm.free()
    group = top.vertex_groups.new(name='Trial anchors')
    weights = []
    for v in mesh.vertices:
        x, y, z = v.co
        # Pin trims, shoulders, placket and the tuck. Feather the transition.
        strength = max((z-1.305)/.058, (1.046-z)/.046,
                       (abs(x)-.159)/.045, (.065-abs(x))/.03 if z>1.30 else 0)
        w = 1 if v.index in border else min(1, max(0, strength))
        weights.append(w)
        if w:
            group.add([v.index], w, 'REPLACE')
    shell = [m for m in top.modifiers if m.show_viewport]
    for m in shell:
        m.show_viewport = False
    mod = top.modifiers.new('Static drape', 'CLOTH')
    settings = mod.settings
    settings.vertex_group_mass = group.name
    settings.quality = 5
    settings.mass = .2
    settings.bending_stiffness = .45
    mod.collision_settings.distance_min = .004
    mod.collision_settings.collision_quality = 3
    mod.point_cache.frame_start = 1
    mod.point_cache.frame_end = frames
    start = np.array([v.co[:] for v in mesh.vertices])
    def inside(positions):
        # Approximate sign using nearest surface normal, not a penetration depth.
        return sum((p-hit).dot(n)<-.001 for p in positions
                   for hit,n,_,_ in [tree.find_nearest(p)])
    before = inside([v.co for v in mesh.vertices])
    for frame in range(1, frames+1):
        scene.frame_set(frame)
        ob = top.evaluated_get(bpy.context.evaluated_depsgraph_get())
        coords = np.array([v.co[:] for v in ob.data.vertices])
        delta = np.linalg.norm(coords-start, axis=1)
        if not np.isfinite(delta).all() or delta.max() > .12:
            raise ValueError(f'Unstable cloth at frame {frame}')
        print('frame',frame,round(delta.max(),5),flush=True)
    after = inside([v.co for v in ob.data.vertices])
    top.modifiers.remove(mod)
    for m in shell:
        m.show_viewport = True
    bpy.data.objects.remove(proxy, do_unlink=True)
    scene.frame_set(1)
    for v, co in zip(mesh.vertices, coords):
        v.co = co
    mesh.update()
    bpy.context.view_layer.update()
    return dict(frames=frames, vertices=len(start), free=sum(w<1 for w in weights),
                max_mm=round(delta.max()*1000,2), mean_mm=round(delta.mean()*1000,2),
                inside_before=before, inside_after=after)
