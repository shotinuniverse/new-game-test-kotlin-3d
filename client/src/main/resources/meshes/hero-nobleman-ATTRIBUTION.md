# Hero nobleman underwear preview — attribution

Current `hero-nobleman-underwear-preview.glb` (since 28 Dec 2026, build `notes/hero-model/rig-01/candidate-final.glb`):

- **Body and eye meshes:** `Body Male - Realistic` from the **Blender Human Base Meshes bundle v1.4.1** (Blender Studio / Dan Ulrich and community contributors), licensed **CC0 1.0** (public domain). Source: https://www.blender.org/download/demo-files/#assets (asset bundles, Human Base Meshes v1.4.1).
- **Modifications in this project:** lean build reshaping, face sculpt adjustments, cloth-draped cotton undershirt (Blender Cloth simulation) with smooth collar/cuff bindings and placket, fitted high-waist long drawers, generated skin/cotton/horn/eye PNG base-color textures.
- **Hair, eyebrows, moustache, sideburns and beard:** procedurally generated hair cards (ribbon strips along project-authored strand curves) with procedurally generated RGBA strand textures (`alphaMode: MASK`), plus dark root-base shells under them.
- **Skeleton and skin weights:** the project's existing 46-bone legacy/investigator skeleton (`Investigator skeleton`: names and hierarchy preserved for client compatibility; joint positions fitted to the new mesh's measured anatomy) and new analytic weights (max 4 influences per vertex, verified weights transferred/whitelisted per garment layer).

Previous version of `hero-nobleman-underwear-preview.glb` (based on *The Nobleman* by nada.sharafuddin, CC BY 4.0, plus Rough Linen CC0 maps) is backed up locally with its original attribution in `notes/hero-model/rig-01/backup/` (`hero-nobleman-underwear-preview.glb`, `hero-nobleman-ATTRIBUTION.md`).
