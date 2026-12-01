#!/usr/bin/env python3
"""Select portable scene, character and ambience assets; never modify source packages."""
from pathlib import Path
import gzip
import hashlib
import json
import struct
import tarfile
import zlib
import subprocess
import tempfile

APP = Path(__file__).resolve().parents[1]
ROOT = APP.parents[2]
FOREST = 'POLYGON Meadow Forest - Nature Biomes - Low Poly 3D Art by Synty v1.10.3.unitypackage'
FANTASY = 'Anime Fantasy Pack 2 1.0.unitypackage'
BASE = 'Assets/Synty/PolygonNatureBiomes/PNB_Meadow_Forest/'
MODELS = {
    'tree': 'SM_Env_Tree_Meadow_01.fbx', 'birch': 'SM_Env_Tree_Birch_01.fbx',
    'rock': 'SM_Env_Rock_01.fbx', 'roundrock': 'SM_Env_Rock_Round_01.fbx',
    'grass': 'SM_Env_Grass_Med_Clump_01.fbx', 'flowers': 'SM_Env_Wildflowers_Patch_01.fbx',
    'mushrooms': 'SM_Prop_Mushroom_Group_03.fbx', 'tent': 'SM_Prop_Camp_Tent_01.fbx',
    'runestone': 'SM_Prop_StoneRunes_01.fbx',
    'village-cabin':'SM_Bld_Stone_Cabin_01.fbx', 'village-mill':'SM_Bld_Windmill_01.fbx',
    'village-well':'SM_Prop_Well_01.fbx', 'village-fence':'SM_Prop_Meadow_Fence_01.fbx',
    'fruit':'SM_Env_Tree_Fruit_01.fbx',
}
TEXTURES = {
    'palette': 'Textures/PolygonNatureBiomes_Meadow_Texture_01.png',
    'leaves': 'Textures/Plants/leafPatch_04.tga', 'birch-leaves': 'Textures/Plants/leafPatch_01.tga',
    'branches': 'Textures/Plants/Branches_01.tga', 'grass-blades': 'Textures/Plants/Grass_Mid_01.tga',
    'flowers': 'Textures/Plants/WildFlowers_01.tga',
    'ground-grass': 'Terrain/Grass_Texture_01.png', 'ground-dirt': 'Terrain/Dirt_Texture_01.png',
}

def tga_png(data):
    ident, cmap, kind = data[:3]
    width, height = struct.unpack_from('<HH', data, 12)
    depth, flags = data[16:18]
    if cmap or kind not in (2, 10) or depth not in (24, 32):
        raise ValueError('Unsupported TGA format')
    step, offset = depth // 8, 18 + ident
    size = width * height * step
    if kind == 2:
        decoded = data[offset:offset+size]
    else:
        decoded = bytearray()
        while len(decoded) < size:
            packet = data[offset]; offset += 1
            count = (packet & 127) + 1
            if packet & 128:
                decoded.extend(data[offset:offset+step] * count); offset += step
            else:
                decoded.extend(data[offset:offset+step*count]); offset += step*count
    if len(decoded) != size:
        raise ValueError('Invalid TGA pixel count')
    rgba = bytearray(width * height * 4)
    rgba[0::4] = decoded[2::step]; rgba[1::4] = decoded[1::step]; rgba[2::4] = decoded[0::step]
    rgba[3::4] = decoded[3::step] if step == 4 else bytes([255]) * (width * height)
    rows = [bytes(rgba[y*width*4:(y+1)*width*4]) for y in range(height)]
    if flags & 16:
        rows = [b''.join(row[x:x+4] for x in range(len(row)-4, -1, -4)) for row in rows]
    if not flags & 32:
        rows.reverse()
    def chunk(kind, payload):
        return struct.pack('>I', len(payload)) + kind + payload + struct.pack('>I', zlib.crc32(kind + payload) & 0xffffffff)
    return b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 6, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(b''.join(b'\0'+r for r in rows))) + chunk(b'IEND', b'')

def main():
    selections = {BASE+'Models/'+v: 'models/'+k+'.fbx' for k,v in MODELS.items()}
    selections.update({BASE+v: 'textures/'+k+'.png' for k,v in TEXTURES.items()})
    selections.update({
        'Assets/Synty/PolygonGeneric/Models/SM_Gen_Env_Tree_Pine_01.fbx':'models/pine.fbx',
        'Assets/Synty/PolygonGeneric/Models/SM_Gen_Env_Fern_01.fbx':'models/fern.fbx',
        'Assets/Synty/PolygonGeneric/Models/SM_Gen_Env_Lilypads_01.fbx':'models/lilypad.fbx',
        'Assets/Synty/PolygonGeneric/Textures/Alts/Generic_01_A.png':'textures/generic-palette.png',
        BASE+'FX/FX_Textures/Butterfly_01.png':'textures/butterfly.png',
        'Assets/Synty/PNB_Core/Textures/Bird_Wings_01.png':'textures/bird-wings.png',
    })
    guy = 'Assets/AnimeFantasyPack2/AnimeGuySwordsman/'
    fantasy = {guy+'Mesh/SK_Guy_Swordsman.fbx': 'models/traveller.fbx'}
    fantasy.update({guy+'Texture/'+name: 'textures/'+out+'.png' for name,out in {
        'T_Body_Albedo.tga':'traveller-body', 'T_Clothes_Albedo.tga':'traveller-clothes',
        'T_Hair_Albedo.tga':'traveller-hair',
    }.items()})
    records = []
    def save(package, source, output, data):
        converted = tga_png(data) if source.lower().endswith('.tga') else data
        target = APP/'res/world'/output
        target.parent.mkdir(parents=True,exist_ok=True); target.write_bytes(converted)
        records.append(dict(package=str(package.relative_to(ROOT)),source=source,output='res/world/'+output,
                            source_sha256=hashlib.sha256(data).hexdigest(),sha256=hashlib.sha256(converted).hexdigest()))

    # The supplied Meadow archive fails gzip CRC. Its existing extracted library has
    # per-file hashes; validate those instead of silently ignoring archive integrity.
    library = ROOT/'external/extracted/meadow-forest/res/forest/complete'
    catalog = {r[2]:r[0] for r in (line.split('\t',2) for line in (library/'catalog.tsv').read_text().splitlines()) if len(r)==3 and r[1]=='1'}
    hashes = {f['output']:f['sha256'] for f in json.loads((library/'manifest.json').read_text())['files']}
    for source, output in sorted(selections.items()):
        relative = catalog[source]+'/asset'
        data = (library/relative).read_bytes()
        if hashlib.sha256(data).hexdigest() != hashes[relative]:
            raise ValueError('Extracted forest asset checksum mismatch: '+source)
        save(ROOT/'external/unity/synty'/FOREST,source,output,data)

    package = ROOT/'external/unity/anime-fantasy'/FANTASY
    # Two sequential passes avoid repeated seeks through the large compressed archive.
    selected = {}
    with gzip.open(package, 'rb') as stream, tarfile.open(fileobj=stream, mode='r|') as archive:
        for member in archive:
            if not member.name.endswith('/pathname'): continue
            source = archive.extractfile(member).read().decode('utf-8').split('\n')[0].rstrip('\0\r')
            if source in fantasy:
                selected[member.name.rsplit('/',1)[0]+'/asset'] = source
    missing = set(fantasy)-set(selected.values())
    if missing: raise ValueError('Missing Fantasy assets: '+repr(sorted(missing)))
    found = set()
    with gzip.open(package, 'rb') as stream, tarfile.open(fileobj=stream, mode='r|') as archive:
        for member in archive:
            source = selected.get(member.name)
            if source is None: continue
            save(package,source,fantasy[source],archive.extractfile(member).read())
            found.add(source)
    if found != set(fantasy): raise ValueError('Missing selected Fantasy data')
    package = ROOT/'external/unity/toon-rts/Toon RTS Units - Barbarians 1.1.unitypackage'
    base = 'Assets/Toon_RTS/Barbarians/'
    worker = {
        base+'models/single_mesh/BRB_SM_worker.FBX':'models/worker.fbx',
        base+'animation/Worker/BRB_worker_12_working_A.FBX':'models/worker-work.fbx',
        base+'models/Materials/BRB_StandardUnits_texture.tga':'textures/worker.png',
        base+'animation/Worker/BRB_worker_wood_02_walk.FBX':'models/worker-carry.fbx',
        base+'animation/Worker/BRB_worker_wood_01_idle.FBX':'models/worker-carry-idle.fbx',
    }
    selected = {}
    with gzip.open(package, 'rb') as stream, tarfile.open(fileobj=stream, mode='r|') as archive:
        for member in archive:
            if member.name.endswith('/pathname'):
                source = archive.extractfile(member).read().decode('utf-8').split('\n')[0].rstrip('\0\r')
                if source in worker: selected[member.name.rsplit('/',1)[0]+'/asset'] = source
    if set(selected.values()) != set(worker): raise ValueError('Missing worker assets')
    found = set()
    with gzip.open(package, 'rb') as stream, tarfile.open(fileobj=stream, mode='r|') as archive:
        for member in archive:
            source = selected.get(member.name)
            if source is not None:
                save(package,source,worker[source],archive.extractfile(member).read())
                found.add(source)
    if found != set(worker): raise ValueError('Missing worker asset data')
    package = ROOT/'external/unity/stylized/HIGHLANDS - Stylized Environment.unitypackage'
    if not package.exists(): package = ROOT/'external/unity/highlands/HIGHLANDS - Stylized Environment.unitypackage'
    base = 'Assets/Raygeas/HIGHLANDS - Stylized Environment/Assets/'
    highlands = {base+'Meshes/Camp/'+source:'models/'+name+'.fbx' for source,name in {
        'Log_1.fbx':'camp-log','Cart.fbx':'camp-cart','Box_1.fbx':'camp-box','Bonfire.fbx':'camp-fire',
    }.items()}
    highlands.update({base+'Textures/Camp/'+source:'textures/'+name+'.png' for source,name in {
        'Log_Albedo.png':'camp-log','Cart_Albedo.png':'camp-cart',
        'Box_Albedo.png':'camp-box','Boiler_Bonfire_Albedo.png':'camp-fire',
    }.items()})
    highlands.update({base+'Audio/'+source:'audio/'+name+'.wav' for source,name in {
        'Environment/Fire/Fire_1.wav':'camp-fire','Forest/Winds/Wind_1.wav':'forest-wind',
        'Forest/Ravens/Crow_1.wav':'forest-bird',
    }.items()})
    selected = {}
    with gzip.open(package, 'rb') as stream, tarfile.open(fileobj=stream, mode='r|') as archive:
        for member in archive:
            if member.name.endswith('/pathname'):
                source = archive.extractfile(member).read().decode('utf-8').split('\n')[0].rstrip('\0\r')
                if source in highlands: selected[member.name.rsplit('/',1)[0]+'/asset'] = source
    if set(selected.values()) != set(highlands): raise ValueError('Missing Highlands assets')
    found = set()
    with gzip.open(package, 'rb') as stream, tarfile.open(fileobj=stream, mode='r|') as archive:
        for member in archive:
            source = selected.get(member.name)
            if source is not None:
                save(package,source,highlands[source],archive.extractfile(member).read())
                found.add(source)
    if found != set(highlands): raise ValueError('Missing Highlands asset data')
    def portable(package, selections):
        selected = {}
        with gzip.open(package, 'rb') as stream, tarfile.open(fileobj=stream, mode='r|') as archive:
            for member in archive:
                if member.name.endswith('/pathname'):
                    source = archive.extractfile(member).read().decode('utf-8').split('\n')[0].rstrip('\0\r')
                    if source in selections: selected[member.name.rsplit('/',1)[0]+'/asset'] = source
            while stream.read(1024*1024): pass  # Validate gzip trailer, including CRC.
        if set(selected.values()) != set(selections):
            raise ValueError('Missing portable assets: '+repr(sorted(set(selections)-set(selected.values()))))
        found = set()
        with gzip.open(package, 'rb') as stream, tarfile.open(fileobj=stream, mode='r|') as archive:
            for member in archive:
                source = selected.get(member.name)
                if source is not None:
                    save(package,source,selections[source],archive.extractfile(member).read()); found.add(source)
            while stream.read(1024*1024): pass
        if found != set(selections): raise ValueError('Missing portable asset data')

    base = 'Assets/Raygeas/Grasslands - Stylized Nature/Assets/'
    grasslands = {base+'Models/'+source:'models/'+name+'.fbx' for source,name in {
        'Vegetation/Grass_1.fbx':'meadow-tuft', 'Vegetation/Grass_3.fbx':'meadow-tall',
        'Vegetation/Bush_Small.fbx':'meadow-bush', 'Vegetation/Flowers_2.fbx':'meadow-bloom',
        'Vegetation/Lotus_Group_1.fbx':'lotus', 'Environment/Arch_1.fbx':'ruin-arch',
        'Environment/Shrine.fbx':'ruin-shrine', 'Environment/Chest.fbx':'cache-chest',
        'Environment/Column_2.fbx':'ruin-column',
        'Environment/Bridge.fbx':'wood-bridge', 'Other/Waterfall.fbx':'waterfall',
    }.items()}
    grasslands.update({base+'Textures/'+source:'textures/'+name+'.png' for source,name in {
        'Vegetation/Grass_1.png':'meadow-tuft', 'Vegetation/Grass_3.png':'meadow-tall',
        'Vegetation/Bush_Leaves.png':'meadow-bush',

        'Vegetation/Flowers_2.png':'meadow-bloom', 'Vegetation/Lotus_Albedo.png':'lotus',
        'Environment/Arch_Albedo.png':'ruin-arch', 'Environment/Shrine_Albedo.png':'ruin-shrine',
        'Environment/Chest_Albedo.png':'cache-chest', 'Environment/Bridge_Albedo.png':'wood-bridge',
        'Environment/Column_1,2 Wall_Albedo.png':'ruin-column',
        'Terrain/Grass_AlbedoSmoothness.png':'meadow-ground',
        'Terrain/GrassMud_AlbedoSmoothness.png':'meadow-mud',

    }.items()})
    grasslands.update({base+'Audio/'+source:'audio/'+name+'.wav' for source,name in {
        'Nature/Water/Water_Creek_1.wav':'water-creek',
        'Nature/Water/Water_Waterfall_Small.wav':'water-fall',
        'Footsteps/Footstep_Grass_1.wav':'step-grass', 'Footsteps/Footstep_Mud_1.wav':'step-mud',
        'Footsteps/Footstep_Sand_1.wav':'step-sand', 'Footsteps/Footstep_Wood_1.wav':'step-wood',
        'Footsteps/Footstep_Stone_1.wav':'step-stone',
    }.items()})
    portable(ROOT/'external/unity/stylized/Grasslands - Stylized Nature Unity2022.unitypackage',grasslands)
    base = 'Assets/PurpleSky/Caribbean Islands/'
    coast = {base+'Models/'+source:'models/'+name+'.fbx' for source,name in {
        'SM_CoconutPalm_03_LODs.fbx':'palm-coconut', 'SM_FanPalm_03_LODs.fbx':'palm-fan',
        'SM_Fern_03_LODs.fbx':'coast-fern', 'SM_Rock_03_LODs.fbx':'coast-rock',
        'FXM_Bird.fbx':'coast-bird',
    }.items()}
    coast.update({base+'Textures/'+source:'textures/'+name+'.png' for source,name in {
        'CoconutPalm/T_CoconutPalmBranches_Albedo.png':'palm-coconut',
        'FanPalm/T_FanPalm_Albedo.png':'palm-fan', 'PalmTrunk/T_PalmTrunk_Albedo.png':'palm-trunk',
        'Fern/T_Fern_Albedo.png':'coast-fern', 'FernTrunk/T_FernTrunk_Albedo.png':'fern-trunk',
        'Rock/T_Rock_Albedo.png':'coast-rock', 'SandDryClean/T_SandDry_Albedo.png':'sand-dry',
        'SandWet/T_SandWet_Albedo.png':'sand-wet',
        'Water/T_WaterFoam_AlbedoAlpha.png':'water-foam',
        'Water/T_WaterWaves_Normal_A.png':'water-normal',

    }.items()})
    portable(ROOT/'external/unity/Caribbean Islands1.1.unitypackage',coast)
    # New packs contain many 4K maps. Bake the same bounded size used by the renderer
    # into portable copies; original archives and source hashes remain untouched.
    portable_records = [r for r in records if 'Grasslands - ' in r['package'] or 'Caribbean Islands' in r['package']]
    pngs = [str(APP/r['output']) for r in portable_records if r['output'].endswith(('.png','.wav'))]
    with tempfile.TemporaryDirectory(prefix='windward-textures-') as classes:
        subprocess.run(['javac','-encoding','UTF-8','-d',classes,str(APP/'tools/PrepareTextures.java')],check=True)
        subprocess.run(['java','-Djava.awt.headless=true','-cp',classes,'PrepareTextures']+pngs,check=True)
    for record in portable_records:
        record['sha256'] = hashlib.sha256((APP/record['output']).read_bytes()).hexdigest()
    manifest = APP/'res/world/asset-manifest.json'
    if manifest.exists():
        outputs = {r['output'] for r in records}
        for previous in json.loads(manifest.read_text())['assets']:
            if previous['output'] not in outputs: (APP/previous['output']).unlink(missing_ok=True)
    manifest.write_text(json.dumps({'forest_input':'external/extracted/meadow-forest/res/forest/complete', 'assets':sorted(records,key=lambda r:r['output'])},ensure_ascii=False,indent=2)+'\n')
    required = APP/'required-apk-entries.txt'
    lines = [s for s in required.read_text().splitlines() if not s.startswith('res/world/')]
    lines += ['res/world/asset-manifest.json'] + sorted(r['output'] for r in records)
    required.write_text('\n'.join(dict.fromkeys(lines))+'\n')
    print('Imported',len(records),'assets from six original packages;',sum((APP/r['output']).stat().st_size for r in records),'runtime bytes')

if __name__ == '__main__': main()
