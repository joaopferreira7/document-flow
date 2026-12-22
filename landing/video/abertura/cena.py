"""Cena da abertura: a nota gira, para de frente e a câmera avança até o total.

Uso: blender -b -P cena.py -- PASTA   (PASTA tem nota.png e verso.png; grava abertura.blend nela)
"""
import json
import math
import sys
from pathlib import Path

import bpy

DIR = Path(sys.argv[sys.argv.index("--") + 1])
FPS, FRAMES = 30, 90
W, H = 2.1, 2.9694  # A4 em decímetros
PX = W / 1000  # um pixel CSS de nota.html
# Centro da tela no fim, em pixels da nota: põe o total sobre o "R$ 1.000,00" do título, 4 vezes maior.
# Se o total ou o título mudarem de lugar, meça de novo.
CENTER, ZOOM = (743.52, 819.98), 4

bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene


def link(obj):
    scene.collection.objects.link(obj)
    return obj


def ease_in_out(p):
    p = min(max(p, 0), 1)
    return p * p * p * (p * (p * 6 - 15) + 10)


# papel: grade fina para a curva sair lisa
NX, NZ = 48, 64
verts = [((i / NX - 0.5) * W, 0, (j / NZ - 0.5) * H) for j in range(NZ + 1) for i in range(NX + 1)]
faces = [(a, a + 1, a + NX + 2, a + NX + 1) for j in range(NZ) for i in range(NX) for a in [j * (NX + 1) + i]]
mesh = bpy.data.meshes.new("Nota")
mesh.from_pydata(verts, [], faces)
uv = mesh.uv_layers.new(name="UV")
for loop in mesh.loops:
    x, _, z = verts[loop.vertex_index]
    uv.data[loop.index].uv = (x / W + 0.5, z / H + 0.5)
mesh.polygons.foreach_set("use_smooth", [True] * len(mesh.polygons))
paper = link(bpy.data.objects.new("Nota", mesh))
paper.shape_key_add(name="Plano")
curl = paper.shape_key_add(name="Curva")
for i, (x, _, z) in enumerate(verts):
    u, v = x / W * 2, z / H * 2
    curl.data[i].co = (x * 0.97, 0.26 * (u * u - 0.4) + 0.10 * math.sin(v * 2.4 + u * 1.1), z)

mat = bpy.data.materials.new("Papel")
nodes, links = mat.node_tree.nodes, mat.node_tree.links
bsdf = next(n for n in nodes if n.type == "BSDF_PRINCIPLED")
bsdf.inputs["Roughness"].default_value = 0.5
bsdf.inputs["Specular IOR Level"].default_value = 0.3


def texture(name, mirrored=False):
    node = nodes.new("ShaderNodeTexImage")
    node.image = bpy.data.images.load(str(DIR / name))
    node.extension = "EXTEND"
    if mirrored:  # o verso é lido por trás
        coord, mapping = nodes.new("ShaderNodeTexCoord"), nodes.new("ShaderNodeMapping")
        mapping.inputs["Scale"].default_value = (-1, 1, 1)
        mapping.inputs["Location"].default_value = (1, 0, 0)
        links.new(coord.outputs["UV"], mapping.inputs["Vector"])
        links.new(mapping.outputs["Vector"], node.inputs["Vector"])
    return node


mix = nodes.new("ShaderNodeMix")
mix.data_type = "RGBA"
sockets = [s for s in mix.inputs if s.type == "RGBA"]
links.new(nodes.new("ShaderNodeNewGeometry").outputs["Backfacing"], mix.inputs[0])
links.new(texture("nota.png").outputs["Color"], sockets[0])
links.new(texture("verso.png", True).outputs["Color"], sockets[1])
links.new(next(s for s in mix.outputs if s.type == "RGBA"), bsdf.inputs["Base Color"])
mesh.materials.append(mat)

# luz fixa: o brilho corre pelo papel enquanto ele gira
target = link(bpy.data.objects.new("Alvo", None))


def area(name, loc, size, power, color):
    data = bpy.data.lights.new(name, "AREA")
    data.size, data.energy, data.color = size, power, color
    obj = link(bpy.data.objects.new(name, data))
    obj.location = loc
    track = obj.constraints.new("TRACK_TO")
    track.target, track.track_axis, track.up_axis = target, "TRACK_NEGATIVE_Z", "UP_Y"


area("Principal", (-3.5, -7, 4.5), 4, 740, (1, 0.98, 0.95))
area("Azul", (5, 2.5, 1.5), 3, 290, (0.30, 0.62, 1))
area("Ambar", (-5, 3, -1), 2.5, 260, (1, 0.62, 0.2))
world = bpy.data.worlds.new("Fundo")
scene.world = world
sky = next(n for n in world.node_tree.nodes if n.type == "BACKGROUND")
sky.inputs["Color"].default_value = (0.55, 0.68, 1, 1)
sky.inputs["Strength"].default_value = 0.32

cam = link(bpy.data.objects.new("Camera", bpy.data.cameras.new("Camera")))
cam.data.lens, cam.data.sensor_width = 50, 36
cam.data.clip_start = 0.05
cam.rotation_euler = (math.pi / 2, 0, 0)
scene.camera = cam
far, near = 9.0, 1920 / ZOOM * PX * 50 / 36
end_x, end_z = (CENTER[0] - 500) * PX, (707 - CENTER[1]) * PX

for f in range(FRAMES + 1):
    t = f / FPS
    turn = 1 - (1 - min(t / 1.9, 1)) ** 2.4
    left = 1 - turn
    paper.rotation_euler = (math.radians(9) * left, math.radians(-7) * left, math.radians(35 + 325 * turn))
    paper.keyframe_insert("rotation_euler", frame=f)
    curl.value = left ** 0.8
    curl.keyframe_insert("value", frame=f)
    push = ease_in_out((t - 1.4) / 1.35)
    dist = far * (near / far) ** push
    # o enquadramento desliza junto com o zoom, sem passar do ponto
    slide = (far - dist) / (far - near)
    cam.location = (end_x * slide, -dist, end_z * slide)
    cam.keyframe_insert("location", frame=f)

scene.frame_start, scene.frame_end = 0, FRAMES - 1
r = scene.render
r.engine, r.fps = "CYCLES", FPS
r.resolution_x, r.resolution_y, r.resolution_percentage = 1920, 1080, 100
r.film_transparent = True
r.use_motion_blur, r.motion_blur_shutter = True, 0.5
r.image_settings.file_format, r.image_settings.color_mode = "PNG", "RGBA"
r.filepath = str(DIR / "q" / "####")
scene.view_settings.view_transform = "Standard"
scene.cycles.samples, scene.cycles.use_denoising = 128, True
out = DIR / "abertura.blend"
bpy.ops.wm.save_as_mainfile(filepath=str(out))
print("@@JSON@@" + json.dumps({"ok": True, "saved": str(out), "frames": FRAMES}))
