"""Draw cross-section components from mesh_diagnostics JSON as SVG."""
import html
import json
from pathlib import Path
import sys

src,out=map(Path,sys.argv[1:3])
if out.exists(): raise FileExistsError(out)
data=json.loads(src.read_text(encoding='utf8'))
sections=data['sections']
canvas=['<svg xmlns="http://www.w3.org/2000/svg" width="1200" height="600" viewBox="0 0 1200 600">',
        '<rect width="1200" height="600" fill="#faf8f1"/>']
for i,(height,comps) in enumerate(sections.items()):
    ox=(i%4)*300+150; oy=(i//4)*300+155; scale=300
    canvas.append(f'<text x="{ox-125}" y="{oy-125}" font-family="sans-serif" font-size="16">Z={html.escape(height)} world units</text>')
    for comp in comps:
        color='#1c557a' if comp['closed'] else '#c63e2d'
        for seg in comp['segments']:
            x1,y1=seg[0];x2,y2=seg[1]
            canvas.append(f'<line x1="{ox+x1*scale:.3f}" y1="{oy-y1*scale:.3f}" x2="{ox+x2*scale:.3f}" y2="{oy-y2*scale:.3f}" stroke="{color}" stroke-width="1.4"/>')
canvas.append('</svg>')
out.write_text('\n'.join(canvas),encoding='utf8')
