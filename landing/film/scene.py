"""Filme da página: três papéis caem na mesa, a câmera acha o preço errado e o carimbo bate.

blender -b --python scene.py -- <pasta das texturas> <pasta de saída> <wide|tall|video> <quadros: 0-173, 0,40,90 ou 999> <amostras> <escala %>
Tudo é calculado por quadro, sem keyframes: a página controla o tempo pela rolagem.
"""
import math, sys, os
import bpy
from mathutils import Vector, Euler, noise

TEX, OUT, SHAPE, FRAMES, SAMPLES, SCALE = sys.argv[sys.argv.index('--') + 1:]
TALL = SHAPE == 'tall'
W, H = 4.0, 5.0
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene

# ---------- utilidades
def lerp(a, b, t): return a + (b - a) * t
def mix(a, b, t): return tuple(lerp(x, y, t) for x, y in zip(a, b))
def clamp(t): return max(0.0, min(1.0, t))
def smooth(t): t = clamp(t); return t * t * t * (t * (6 * t - 15) + 10)
def span(f, a, b): return clamp((f - a) / (b - a))
def keyed(f, keys):
    """Interpola suave entre (quadro, valores)."""
    for (fa, a), (fb, b) in zip(keys, keys[1:]):
        if f <= fb: return mix(a, b, smooth(span(f, fa, fb)))
    return keys[-1][1]
def srgb(hexa):
    c = [int(hexa[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    return tuple(x / 12.92 if x <= .04045 else ((x + .055) / 1.055) ** 2.4 for x in c) + (1,)

def material(name, color, rough=.5, **extra):
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = m.node_tree.nodes['Principled BSDF']
    b.inputs['Base Color'].default_value = color; b.inputs['Roughness'].default_value = rough
    for k, v in extra.items(): b.inputs[k.replace('_', ' ')].default_value = v
    return m

# ---------- papéis
NU, NV = 40, 50
def paper(name, back):
    mesh = bpy.data.meshes.new(name)
    verts = [((i / NU - .5) * W, (j / NV - .5) * H, 0) for j in range(NV + 1) for i in range(NU + 1)]
    faces = [(j * (NU + 1) + i, j * (NU + 1) + i + 1, (j + 1) * (NU + 1) + i + 1, (j + 1) * (NU + 1) + i)
             for j in range(NV) for i in range(NU)]
    mesh.from_pydata(verts, [], faces)
    uv = mesh.uv_layers.new()
    for loop in mesh.loops:
        x, y, _ = verts[loop.vertex_index]; uv.data[loop.index].uv = (x / W + .5, y / H + .5)
    mesh.shade_smooth()
    o = bpy.data.objects.new(name, mesh); scene.collection.objects.link(o)
    m = material(name, (1, 1, 1, 1), .62, Specular_IOR_Level=.25)
    nt = m.node_tree; b = nt.nodes['Principled BSDF']; out = nt.nodes['Material Output']
    img = nt.nodes.new('ShaderNodeTexImage'); img.image = bpy.data.images.load(f'{TEX}/{name}.png'); img.interpolation = 'Cubic'
    geo = nt.nodes.new('ShaderNodeNewGeometry')
    face = nt.nodes.new('ShaderNodeMix'); face.data_type = 'RGBA'
    face.inputs['B'].default_value = back
    nt.links.new(geo.outputs['Backfacing'], face.inputs['Factor'])
    nt.links.new(img.outputs['Color'], face.inputs['A']); nt.links.new(face.outputs['Result'], b.inputs['Base Color'])
    grain = nt.nodes.new('ShaderNodeTexNoise'); grain.inputs['Scale'].default_value = 900
    bump = nt.nodes.new('ShaderNodeBump'); bump.inputs['Strength'].default_value = .05
    nt.links.new(grain.outputs['Fac'], bump.inputs['Height']); nt.links.new(bump.outputs['Normal'], b.inputs['Normal'])
    # a luz atravessa um pouco: é o que faz parecer papel, e não plástico
    glow = nt.nodes.new('ShaderNodeBsdfTranslucent'); nt.links.new(face.outputs['Result'], glow.inputs['Color'])
    both = nt.nodes.new('ShaderNodeMixShader'); both.inputs[0].default_value = .22
    nt.links.new(b.outputs[0], both.inputs[1]); nt.links.new(glow.outputs[0], both.inputs[2]); nt.links.new(both.outputs[0], out.inputs[0])
    o.data.materials.append(m)
    return o, verts

papers = {n: paper(n, srgb(c)) for n, c in (('pedido', '#ffd23f'), ('nota', '#fbfaf6'), ('pagamento', '#ff9fb6'))}

def shape(name, pos, rot, bend, angle, seed):
    """Curva a folha como um cilindro, com uma ondulação leve; no fim assenta na mesa."""
    o, base = papers[name]
    ca, sa = math.cos(angle), math.sin(angle)
    ripple = min(abs(bend) * .5, .09)
    for v, (x, y, _) in zip(o.data.vertices, base):
        s, p = x * ca + y * sa, -x * sa + y * ca
        if abs(bend) > 1e-4: s2, z = math.sin(bend * s) / bend, (1 - math.cos(bend * s)) / bend
        else: s2, z = s, 0
        z += ripple * noise.noise(Vector((x * .55 + seed, y * .55, seed)))
        v.co = (s2 * ca - p * sa, s2 * sa + p * ca, z)
    o.data.update()
    o.location = pos; o.rotation_euler = Euler(rot, 'XYZ')

# ---------- mesa, luz
bpy.ops.mesh.primitive_plane_add(size=300); table = bpy.context.object
mt = material('mesa', srgb('#1f49e0'), .55, Specular_IOR_Level=.3)
table.data.materials.append(mt)

def light(kind, loc, target, energy, size, color):
    d = bpy.data.lights.new(kind, kind); d.energy = energy; d.color = color
    if kind == 'SUN': d.angle = math.radians(size)
    else: d.size = size
    o = bpy.data.objects.new(kind, d); scene.collection.objects.link(o); o.location = loc
    o.rotation_euler = (Vector(target) - Vector(loc)).to_track_quat('-Z', 'Y').to_euler(); return o
light('SUN', (-7, -1.5, 10), (0, 0, 0), 3.9, 3.0, (1, .955, .87))
light('AREA', (9, -4, 9), (0, 0, 0), 420, 9, (.86, .92, 1))
world = bpy.data.worlds.new('w'); scene.world = world; world.use_nodes = True
world.node_tree.nodes['Background'].inputs[0].default_value = (.86, .91, 1, 1)
world.node_tree.nodes['Background'].inputs[1].default_value = .5

# ---------- carimbo
def lathe(profile, mat, steps=96):
    verts = [(r * math.cos(2 * math.pi * i / steps), r * math.sin(2 * math.pi * i / steps), z) for r, z in profile for i in range(steps)]
    faces = [(j * steps + i, j * steps + (i + 1) % steps, (j + 1) * steps + (i + 1) % steps, (j + 1) * steps + i)
             for j in range(len(profile) - 1) for i in range(steps)]
    m = bpy.data.meshes.new('torno'); m.from_pydata(verts, [], faces); m.shade_smooth(); m.materials.append(mat)
    o = bpy.data.objects.new('torno', m); scene.collection.objects.link(o); return o
def spline(points, n=14):
    out = []
    for i in range(len(points) - 1):
        p = [points[max(i - 1, 0)], points[i], points[i + 1], points[min(i + 2, len(points) - 1)]]
        for k in range(n):
            t = k / n
            out.append(tuple(.5 * (2 * p[1][c] + (p[2][c] - p[0][c]) * t + (2 * p[0][c] - 5 * p[1][c] + 4 * p[2][c] - p[3][c]) * t * t
                             + (3 * p[1][c] - p[0][c] - 3 * p[2][c] + p[3][c]) * t ** 3) for c in (0, 1)))
    return [(max(r, .0005), z) for r, z in out + [points[-1]]]

lacquer = material('laca', srgb('#d8131f'), .16, Coat_Weight=1.0, Coat_Roughness=.04)
base = material('base', srgb('#16184a'), .28, Coat_Weight=.6, Coat_Roughness=.1)
brass = material('latao', srgb('#e0b04a'), .22, Metallic=1.0)
rubber = material('borracha', srgb('#a3121b'), .6)

SW, SH = 3.0, .98
stamp = bpy.data.objects.new('carimbo', None); scene.collection.objects.link(stamp)
def block(size, z, mat, bevel):
    bpy.ops.mesh.primitive_cube_add(size=1, location=(0, 0, z)); o = bpy.context.object
    o.scale = size; bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    mod = o.modifiers.new('b', 'BEVEL'); mod.width = bevel; mod.segments = 5; o.data.shade_smooth(); o.data.materials.append(mat); o.parent = stamp
block((SW, SH, .12), .06, rubber, .02)
block((SW + .16, SH + .16, .42), .33, base, .07)
for prof, mat in ((spline([(.44, .54), (.44, .62), (.36, .68), (.34, .76)]), brass),
                  (spline([(.33, .74), (.27, .95), (.25, 1.25), (.36, 1.65), (.5, 2.05), (.5, 2.35), (.33, 2.62), (.0005, 2.7)]), lacquer)):
    lathe(prof, mat).parent = stamp

def decal(name, w, h, img):
    bpy.ops.mesh.primitive_plane_add(size=1); o = bpy.context.object; o.scale = (w, h, 1)
    m = material(name, (1, 1, 1, 1), .5); nt = m.node_tree; b = nt.nodes['Principled BSDF']
    t = nt.nodes.new('ShaderNodeTexImage'); t.image = bpy.data.images.load(img)
    nt.links.new(t.outputs['Color'], b.inputs['Base Color'])
    k = nt.nodes.new('ShaderNodeMath'); k.operation = 'MULTIPLY'; k.inputs[1].default_value = .93
    nt.links.new(t.outputs['Alpha'], k.inputs[0]); nt.links.new(k.outputs[0], b.inputs['Alpha'])
    o.data.materials.append(m); o.visible_shadow = False; return o
ink = decal('tinta', SW * 1.02, SW * 1.02 * 700 / 1600, f'{TEX}/carimbo.png')

# ---------- lápis vermelho em volta do preço
def ring(w, h):
    curve = bpy.data.curves.new('lapis', 'CURVE'); curve.dimensions = '3D'; curve.bevel_depth = .027; curve.bevel_resolution = 3
    sp = curve.splines.new('POLY'); N = 150; sp.points.add(N)
    for i in range(N + 1):
        t = i / N; a = 2.35 + t * 2 * math.pi * 1.17
        r = 1 + .07 * math.sin(a * 1.5 + .6) + .09 * (t - .5)
        sp.points[i].co = (w * r * math.cos(a), h * r * math.sin(a) + .02 * math.sin(3 * a), 0, 1)
        sp.points[i].radius = .55 + .6 * math.sin(math.pi * min(1, t * 1.05)) ** .5 + .05 * math.sin(i * 1.7)
    curve.materials.append(RED)
    o = bpy.data.objects.new('lapis', curve); scene.collection.objects.link(o); o.scale = (1, 1, .12); return o
def trace(o, t): o.data.bevel_factor_end = max(smooth(t), .001); o.hide_render = t <= 0
RED = material('lapis', srgb('#e0161f'), .8)
pencil = ring(.5, .31)

# ---------- câmera
cam = bpy.data.objects.new('cam', bpy.data.cameras.new('cam')); scene.collection.objects.link(cam); scene.camera = cam
cam.data.lens = 50; cam.data.sensor_height = 36; cam.data.sensor_fit = 'VERTICAL' if TALL else 'HORIZONTAL'
def aim(tx, ty, tz, dist, pitch, yaw, roll=0):
    """pitch 0 olha reto para baixo; 90 olha na horizontal."""
    p, y = math.radians(pitch), math.radians(yaw)
    cam.location = (tx + dist * math.sin(p) * math.sin(y), ty - dist * math.sin(p) * math.cos(y), tz + dist * math.cos(p))
    cam.rotation_euler = Euler((p, 0, y), 'XYZ'); cam.rotation_euler.rotate_axis('Z', math.radians(roll))

PRICE = (1.4, .5)   # centro do preço do parafuso, na folha
if TALL:
    # em pé, a nota fica por cima e as outras duas aparecem dos lados
    REST = {'pedido': (-1.35, 3.7, .02), 'nota': (.95, 0, .17), 'pagamento': (-1.35, -3.9, .02)}
    AIR = {'pedido': (-1.9, .9, 2.6), 'nota': (1.3, -1.7, 4.4), 'pagamento': (-1.7, -4.6, 1.9)}
    CAM = [(0, (-.1, 4.9, 2.2, 19.5, 36, 5, 0)), (34, (-.1, 3.6, 1.6, 19.5, 28, 0, 0)), (68, (-.2, -.6, 0, 20.5, 5, 0, 0)), (74, (-.2, -.6, 0, 20.3, 5, 0, 0)),
           (96, (.95, 1.7, 0, 10.6, 5, 0, -1)), (104, (.95, 1.7, 0, 10.4, 5, 0, -1)), (118, (.7, -.3, .6, 13, 42, 10, 0)), (149, (.75, -.2, 0, 13.6, 22, 0, 0))]
else:
    REST = {'pedido': (-4.45, 0, .02), 'nota': (0, .05, .02), 'pagamento': (4.45, -.04, .02)}
    AIR = {'pedido': (1.5, 2.9, 3.6), 'nota': (4.3, -.9, 4.6), 'pagamento': (7.6, 2.6, 1.9)}
    CAM = [(0, (.7, .9, 2.4, 19, 45, 10, 0)), (34, (.7, .7, 1.8, 18.6, 36, 4, 0)), (68, (0, 1.05, 0, 20.5, 8, 0, 0)), (74, (0, 1.05, 0, 20.5, 7, 0, 0)),
           (96, (-1.0, .55, 0, 9.4, 6, 0, -1.2)), (104, (-1.0, .55, 0, 9.2, 6, 0, -1.2)), (118, (-.9, -.1, .8, 11.5, 48, 16, 0)), (149, (-.2, .1, 0, 13.5, 26, -5, 0))]
REST_ROT = {'pedido': .02, 'nota': -.012, 'pagamento': .03}
FLY = {  # rotação no ar, curvatura, direção da curva, quadro em que toca a mesa
    'pedido': ((.55, -.35, .32), .30, .5, 57), 'nota': ((.42, .3, -.2), -.26, 1.1, 62), 'pagamento': ((.5, .42, -.42), .34, -.5, 67)}
STAMP_AT = (-.12, -.68); STAMP_ROT = .11; HIT = 121

if TALL: FLY['nota'] = (*FLY['nota'][:3], 67); FLY['pagamento'] = (*FLY['pagamento'][:3], 61)

INTRO = 24   # quadros de entrada, tocados ao abrir a página; a rolagem começa depois
END = 999    # a imagem do fim da página

def closing():
    fan = {'pagamento': ((-1.1, .5, .02), .22), 'pedido': ((.1, .1, .12), .05), 'nota': ((1.5, -.35, .22), -.13)}
    for i, (name, (pos, turn)) in enumerate(fan.items()): shape(name, pos, (0, 0, turn), .012, .5, i * 7.3)
    pencil.hide_render = ink.hide_render = True
    for c in stamp.children: c.hide_render = False
    stamp.location = (1.5, -.9, .32) if not TALL else (1.5, -1.2, .32); stamp.rotation_euler = (0, 0, -.5)
    aim(*((.2, 2.3, .4, 17, 50, 16, 0) if TALL else (-3.0, .3, .6, 17.5, 52, 16, 0)))

def pose(f):
    if f == END: return closing()
    for i, name in enumerate(('pedido', 'nota', 'pagamento')):
        rot, bend, angle, land = FLY[name]
        x, y, z = AIR[name]; rx, ry, rz = REST[name]
        drift = f / 34
        fall = span(f, 26, land)
        side = smooth(fall); down = fall ** 1.7 * (1.0) if fall < 1 else 1   # acelera e pousa
        cushion = math.sin(math.pi * clamp(span(f, land - 9, land + 7))) * .12   # o ar segura a folha no fim
        air = (x + .25 * math.sin(drift + i), y - .12 * drift, z - .28 * drift)
        enter = 1 - (1 - span(f, -INTRO + i * 3, 0)) ** 3   # chegam depressa e perdem velocidade
        air = (air[0] + (1 - enter) * 1.5, air[1] + (1 - enter) * (17 if TALL else 11), air[2] + (1 - enter) * 2)
        pos = [lerp(air[0], rx, side), lerp(air[1], ry, side), lerp(air[2], rz, down) + cushion]
        turn = 1 - smooth(span(f, 28, land + 3))
        wind = (.10 * math.sin(drift * 1.3 + i * 2), .12 * math.cos(drift * 1.1 + i), .10 * drift)
        r = [(rot[k] + wind[k]) * turn for k in range(3)]; r[2] += REST_ROT[name] * (1 - turn)
        r[0] += (1 - enter) * 1.1; r[2] += (1 - enter) * (.9, -.8, .7)[i]
        b = lerp(bend * (1 + .25 * math.sin(drift * 1.6 + i)), .012 if TALL else .022, smooth(span(f, 30, land + 6)))
        # nunca atravessa a mesa
        reach = abs(math.sin(r[0])) * H / 2 + abs(math.sin(r[1])) * W / 2 + (max(0, -b) * 2.6 if b < 0 else 0)
        pos[2] = max(pos[2], reach * (1 if fall < 1 else .6) + rz)
        if name == 'nota' and HIT <= f < HIT + 4: b *= .2
        shape(name, pos, r, b, angle, i * 7.3)

    nx, ny, nz = REST['nota']
    pencil.location = (nx + PRICE[0] + .06, ny + PRICE[1] - .01, nz + .035)
    draw = span(f, 88, 102); trace(pencil, draw)

    # entra pelo alto, para um instante, bate, segura e sai
    wait = smooth(span(f, 106, 115)); hit = span(f, 117, HIT) ** 2.4; away = smooth(span(f, 125, 144))
    h = lerp(lerp(8.5, 1.9, wait), 0, hit) + away * 9
    tilt = lerp(.35, 0, max(hit, 0)) * (1 - 0) + away * .5
    stamp.location = (nx + STAMP_AT[0] + away * 2.5 + (1 - wait) * 1.5, ny + STAMP_AT[1] + away * 2 + (1 - wait) * 1.5, nz + .05 + h)
    stamp.rotation_euler = (tilt * .5, -tilt * .5 + 0, STAMP_ROT)
    for c in stamp.children: c.hide_render = f < 106 or f > 143
    ink.location = (nx + STAMP_AT[0], ny + STAMP_AT[1], nz + .045); ink.rotation_euler = (0, 0, STAMP_ROT); ink.hide_render = f < HIT

    c = list(keyed(f, CAM))
    if HIT <= f < HIT + 6:   # a mesa treme com a batida
        k = (1 - (f - HIT) / 6) ** 2 * .13; s = int(f - HIT)
        c[0] += k * (1, -.8, .5, -.3, .2, 0)[s]; c[1] += k * (-1, .7, -.4, .3, -.1, 0)[s]; c[6] += k * (4, -3, 2, -1, 0, 0)[s]
    aim(*c)

# ---------- vídeo (landing/video): os mesmos papéis, com o tempo da trilha, a 30 quadros por segundo
if SHAPE == 'video':
    TWICE, PAID = ring(.6, .56), ring(1.16, .37)
    WIDE = keyed(74, CAM); CLOSE = (3.15, -.35, 0, 12.4, 8, 0, -1); CLOSER = (3.2, -.38, 0, 11.7, 7, 0, -1)
    PLAY = [(0, -24), (24, 0), (34, 26), (82, 74), (575, 74), (576, 112), (586, 115.5), (597, 117), (601, 121), (629, 149), (665, 149)]
    def pose_video(v):
        if v >= 666:
            closing(); TWICE.hide_render = PAID.hide_render = True
            back = 1.14 - .14 * (1 - (1 - span(v, 666, 706)) ** 3); return aim(-1.5 - 1.5, .3, .6, 17.5 * back, 52, 16, 0)
        a, b = next((a, b) for a, b in zip(PLAY, PLAY[1:]) if v <= b[0])
        pose(lerp(a[1], b[1], span(v, a[0], b[0])) if v not in (601,) else 121)
        x, y, z = REST['pagamento']
        TWICE.location = (x + 1.43, y - .19, z + .06); PAID.location = (x + .93, y - 1.7, z + .085)
        if v < 576:
            trace(pencil, span(v, 246, 258)); trace(TWICE, span(v, 266, 278)); trace(PAID, span(v, 285, 299))
            if v > 184: aim(*(mix(WIDE, CLOSE, smooth(span(v, 184, 222))) if v <= 222 else mix(CLOSE, CLOSER, span(v, 222, 352))))
        else: trace(TWICE, 1); trace(PAID, 1)

# ---------- render
scene.render.engine = 'CYCLES'
prefs = bpy.context.preferences.addons['cycles'].preferences
prefs.compute_device_type = 'OPTIX'; prefs.get_devices()
for d in prefs.devices: d.use = d.type == 'OPTIX'
cy = scene.cycles; cy.device = 'GPU'; cy.samples = int(SAMPLES); cy.use_denoising = True; cy.denoiser = 'OPTIX'
cy.max_bounces = 6; cy.use_adaptive_sampling = True; cy.seed = 1
r = scene.render; r.resolution_x, r.resolution_y = {'tall': (900, 1600), 'wide': (1600, 900), 'video': (1920, 1080)}[SHAPE]; r.resolution_percentage = int(SCALE)
r.use_persistent_data = True; r.image_settings.file_format = 'PNG'
scene.view_settings.view_transform = 'Khronos PBR Neutral'
os.makedirs(OUT, exist_ok=True)
# o arquivo 000 é o primeiro quadro da entrada
frames = [n for part in FRAMES.split(',') for n in range(int(part.split('-')[0]), int(part.split('-')[-1]) + 1)]
for f in frames:
    pose_video(f) if SHAPE == 'video' else pose(f if f == END else f - INTRO); bpy.context.view_layer.update()
    r.filepath = f'{OUT}/{f:03d}.png'; bpy.ops.render.render(write_still=True); print('QUADRO', f, flush=True)
