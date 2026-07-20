"""Ground-clip auditor/fixer for DeluxeLib AnimationDefinitions.

Parses a vanilla-style LayerDefinition model class (pivots, base rotations, cubes)
and an animation class (Keyframe channels), then simulates bone transforms with the
exact sampling semantics of DeluxeLib's KeyframeBlender:
  - the SOURCE keyframe's interpolation drives each segment (vanilla uses the destination)
  - CATMULLROM uses neighbors [i-1, i, j, j+1]
  - posVec negates Y at build time; rotations/positions ADD onto the base PartPose
Ground plane is model-space y = 24 (entity feet). A cube is an affine image of a box,
so per-bone min clearance is exact from cube corners alone.

Commands:
  scan      report every window where geometry sinks below ground, per offending bone
  pose      per-bone clearance breakdown at one timestamp
  optimize  coordinate-descent over given keyframe slots to clear a window,
            optionally mirroring twin bones and writing results back into the .java

Examples (from repo root):
  python tools/anim_clip.py scan --model src/.../ArpyModel.java --anim src/.../ArpyAnimation.java --name death_ground
  python tools/anim_clip.py pose ... --name death_ground --time 1.28
  python tools/anim_clip.py optimize ... --name death_ground --window 1.16:1.44 \
      --slots arm@1.25:x,arm@1.25:z,wing@1.25:y --mirror arm2=arm,wing2=wing --write
"""
import argparse, math, re, sys

D2R = math.pi / 180.0
GROUND = 24.0

# --------------------------------------------------------------------------- parsing
NUM = r'(-?[\d.]+)F'

def parse_model(src):
    """Returns {bone: {'parent': str|None, 'pivot': (x,y,z), 'rot': (rx,ry,rz) radians,
                       'boxes': [((x,y,z),(dx,dy,dz)), ...]}}"""
    bones, var2name = {}, {}
    for m in re.finditer(
            r'(?:PartDefinition\s+(\w+)\s*=\s*)?(\w+)\.addOrReplaceChild\(\s*"(\w+)"\s*,(.*?)'
            r'PartPose\.(offset|offsetAndRotation)\(([^)]*)\)\s*\)\s*;',
            src, re.S):
        var, parent_var, name, cubes_src, pose_kind, pose_args = m.groups()
        nums = [float(v) for v in re.findall(r'-?[\d.]+(?=F)', pose_args)]
        pivot = tuple(nums[0:3])
        rot = tuple(nums[3:6]) if pose_kind == 'offsetAndRotation' else (0.0, 0.0, 0.0)
        boxes = []
        for bm in re.finditer(r'\.addBox\(\s*' + r',\s*'.join([NUM] * 6), cubes_src):
            v = [float(x) for x in bm.groups()]
            boxes.append(((v[0], v[1], v[2]), (v[3], v[4], v[5])))
        parent = var2name.get(parent_var)  # unknown var (e.g. 'partdefinition') -> root
        bones[name] = {'parent': parent, 'pivot': pivot, 'rot': rot, 'boxes': boxes}
        if var:
            var2name[var] = name
    return bones

def parse_anim(src, name):
    m = re.search(rf"AnimationDefinition\s+{name}\s*=\s*AnimationDefinition\.Builder"
                  rf"\.withLength\(([\d.]+)F\)(.*?)\.build\(\);", src, re.S)
    if not m:
        sys.exit(f"animation '{name}' not found")
    length, body = float(m.group(1)), m.group(2)
    anims = {}
    for bm in re.finditer(
            r'\.addAnimation\("(\w+)",\s*new AnimationChannel\(AnimationChannel\.Targets\.(\w+),(.*?)\)\)'
            r'(?=\s*(?:\.addAnimation|\s*\.build|$))', body, re.S):
        bone, target, keys_src = bm.groups()
        keys = []
        for km in re.finditer(
                r'new Keyframe\(([\d.]+)F,\s*KeyframeAnimations\.(?:degreeVec|posVec)'
                r'\(' + r',\s*'.join([NUM] * 3) + r'\),\s*AnimationChannel\.Interpolations\.(\w+)\)',
                keys_src):
            t, x, y, z, interp = km.groups()
            keys.append((float(t), (float(x), float(y), float(z)), 'L' if interp == 'LINEAR' else 'C'))
        anims.setdefault(bone, {})[target] = keys
    return length, anims

# --------------------------------------------------------------------------- engine math
def catmullrom(t, p0, p1, p2, p3):
    return 0.5 * (2*p1 + (p2-p0)*t + (2*p0 - 5*p1 + 4*p2 - p3)*t*t + (3*p1 - 3*p2 + p3 - p0)*t*t*t)

def sample(keys, t):
    if not keys:
        return (0.0, 0.0, 0.0)
    i = len(keys) - 1
    for idx in range(len(keys)):
        if t <= keys[idx][0]:
            i = max(0, idx - 1)
            break
    j = min(len(keys) - 1, i + 1)
    if i == j:
        return keys[i][1]
    a = max(0.0, min(1.0, (t - keys[i][0]) / (keys[j][0] - keys[i][0])))
    if keys[i][2] == 'L':                      # SOURCE keyframe semantics (KeyframeBlender)
        v1, v2 = keys[i][1], keys[j][1]
        return tuple(v1[k] + (v2[k] - v1[k]) * a for k in range(3))
    v0, v1 = keys[max(0, i-1)][1], keys[i][1]
    v2, v3 = keys[j][1], keys[min(len(keys)-1, j+1)][1]
    return tuple(catmullrom(a, v0[k], v1[k], v2[k], v3[k]) for k in range(3))

def rot_zyx(rx, ry, rz):
    cx, sx, cy, sy, cz, sz = math.cos(rx), math.sin(rx), math.cos(ry), math.sin(ry), math.cos(rz), math.sin(rz)
    return [[cz*cy, cz*sy*sx - sz*cx, cz*sy*cx + sz*sx],
            [sz*cy, sz*sy*sx + cz*cx, sz*sy*cx - cz*sx],
            [-sy,   cy*sx,            cy*cx]]

class Rig:
    def __init__(self, bones, anims):
        self.bones, self.anims = bones, anims
        self.chains = {}
        for b in bones:
            chain, cur = [], b
            while cur is not None:
                chain.append(cur)
                cur = bones[cur]['parent']
            self.chains[b] = list(reversed(chain))     # root..bone

    def local(self, bone, t):
        info = self.bones[bone]
        px, py, pz = info['pivot']
        rx, ry, rz = info['rot']
        ch = self.anims.get(bone, {})
        if 'POSITION' in ch:
            ox, oy, oz = sample(ch['POSITION'], t)
            px += ox; py += -oy; pz += oz              # posVec negates Y
        if 'ROTATION' in ch:
            dx, dy, dz = sample(ch['ROTATION'], t)
            rx += dx * D2R; ry += dy * D2R; rz += dz * D2R
        return (px, py, pz), rot_zyx(rx, ry, rz)

    def bone_depth(self, bone, t):
        """Max units below ground over this bone's cube corners (negative = clear)."""
        boxes = self.bones[bone]['boxes']
        if not boxes:
            return None
        # accumulate transforms root->bone once, then push corners through
        mats = [self.local(b, t) for b in self.chains[bone]]
        worst = -1e9
        for (o, d) in boxes:
            for cx in (o[0], o[0] + d[0]):
                for cy in (o[1], o[1] + d[1]):
                    for cz in (o[2], o[2] + d[2]):
                        x, y, z = cx, cy, cz
                        for (p, m) in reversed(mats):
                            x, y, z = (m[0][0]*x + m[0][1]*y + m[0][2]*z + p[0],
                                       m[1][0]*x + m[1][1]*y + m[1][2]*z + p[1],
                                       m[2][0]*x + m[2][1]*y + m[2][2]*z + p[2])
                        worst = max(worst, y - GROUND)
        return worst

    def depth(self, t, bones=None):
        """(max_depth, offending_bone) over the given bones (default: all with cubes)."""
        worst, who = -1e9, None
        for b in (bones or self.bones):
            d = self.bone_depth(b, t)
            if d is not None and d > worst:
                worst, who = d, b
        return worst, who

# --------------------------------------------------------------------------- commands
def cmd_scan(rig, length, args):
    bones = args.bones.split(',') if args.bones else None
    windows, cur, worst, t = [], None, (0.0, -1e9, ''), 0.0
    while t <= length + 1e-6:
        d, who = rig.depth(t, bones)
        if d > worst[1]:
            worst = (t, d, who)
        if d > args.threshold:
            cur = [t, t, d, {who}] if cur is None else [cur[0], t, max(cur[2], d), cur[3] | {who}]
        elif cur is not None:
            windows.append(cur); cur = None
        t += args.step
    if cur is not None:
        windows.append(cur)
    print(f"worst: t={worst[0]:.2f} depth={worst[1]:.2f} ({worst[2]})")
    for w in windows:
        print(f"  window {w[0]:.2f}-{w[1]:.2f}s  max {w[2]:.2f}  bones: {', '.join(sorted(w[3]))}")
    if not windows:
        print("  no clipping above threshold — animation is clean")

def cmd_pose(rig, length, args):
    print(f"t={args.time:.3f}  (positive depth = below ground)")
    rows = []
    for b in rig.bones:
        d = rig.bone_depth(b, args.time)
        if d is not None:
            rows.append((d, b))
    for d, b in sorted(rows, reverse=True):
        print(f"  {b:12s} {d:7.2f}")

def parse_slots(spec, anims):
    """'arm@1.25:x,wing@1.25:y' -> [(bone, target, time, comp)]; px/py/pz = POSITION."""
    slots = []
    for part in spec.split(','):
        m = re.fullmatch(r'(\w+)@([\d.]+):(p?)([xyz])', part.strip())
        if not m:
            sys.exit(f"bad slot '{part}' (expected bone@time:x|y|z|px|py|pz)")
        bone, time, pos, axis = m.group(1), float(m.group(2)), m.group(3), m.group(4)
        target = 'POSITION' if pos else 'ROTATION'
        comp = 'xyz'.index(axis)
        if bone not in anims or target not in anims[bone]:
            sys.exit(f"no {target} channel for bone '{bone}' in this animation")
        slots.append((bone, target, time, comp))
    return slots

def key_index(anims, bone, target, time):
    for idx, (t, _, _) in enumerate(anims[bone][target]):
        if abs(t - time) < 1e-4:
            return idx
    sys.exit(f"no keyframe at t={time} on {bone}/{target}")

def set_val(anims, slot, val, mirrors):
    bone, target, time, comp = slot
    ki = key_index(anims, bone, target, time)
    t, vec, interp = anims[bone][target][ki]
    v = list(vec); v[comp] = val
    anims[bone][target][ki] = (t, tuple(v), interp)
    twin = mirrors.get(bone)
    if twin and twin in anims and target in anims[twin]:
        ki2 = key_index(anims, twin, target, time)
        t2, vec2, i2 = anims[twin][target][ki2]
        mv = list(vec2)
        if target == 'ROTATION':
            mv[comp] = val if comp == 0 else -val      # mirror: (x, -y, -z)
        else:
            mv[comp] = -val if comp == 0 else val      # mirror: (-x, y, z)
        anims[twin][target][ki2] = (t2, tuple(mv), i2)

def cmd_optimize(rig, length, args):
    anims = rig.anims
    mirrors = dict(p.split('=')[::-1] for p in args.mirror.split(',')) if args.mirror else {}
    # mirror spec 'wing2=wing' means: editing wing also updates wing2
    slots = parse_slots(args.slots, anims)
    t0, t1 = (float(v) for v in args.window.split(':'))
    bones = args.bones.split(',') if args.bones else None

    def window_max():
        d, t = -1e9, t0
        while t <= t1 + 1e-9:
            d = max(d, rig.depth(t, bones)[0])
            t += args.step
        return d

    def get_val(slot):
        bone, target, time, comp = slot
        return anims[bone][target][key_index(anims, bone, target, time)][1][comp]

    orig = [get_val(s) for s in slots]
    print(f"before: window max depth {window_max():.2f}")
    for r in range(args.rounds):
        for si, slot in enumerate(slots):
            lo, hi = orig[si] - args.range, orig[si] + args.range
            best_v, best_score = get_val(slot), None
            steps = 25 if r < 2 else 41
            for k in range(steps):
                v = lo + (hi - lo) * k / (steps - 1)
                set_val(anims, slot, v, mirrors)
                score = max(0.0, window_max()) * 100 + abs(v - orig[si]) * 0.05
                if best_score is None or score < best_score - 1e-6:
                    best_score, best_v = score, v
            set_val(anims, slot, best_v, mirrors)
    print(f"after:  window max depth {window_max():.2f}")

    touched = {}
    for s in slots:
        bone, target, time, comp = s
        for b in [bone] + ([mirrors[bone]] if bone in mirrors else []):
            if b in anims and target in anims[b]:
                ki = key_index(anims, b, target, time)
                touched[(b, target, time)] = anims[b][target][ki][1]
    print("values:")
    for (b, target, time), vec in sorted(touched.items()):
        print(f"  {b}@{time} {target}: ({vec[0]:.4g}, {vec[1]:.4g}, {vec[2]:.4g})")

    if args.write:
        write_back(args.anim_path, args.name, touched)
        print(f"written back to {args.anim_path}")

def fmt(v):
    s = f"{v:.4f}".rstrip('0').rstrip('.')
    if '.' not in s:
        s += '.0'
    return s + 'F'

def write_back(path, anim_name, touched):
    with open(path, encoding='utf-8') as f:
        src = f.read()
    m = re.search(rf"(AnimationDefinition\s+{anim_name}\s*=\s*AnimationDefinition\.Builder"
                  rf"\.withLength\([\d.]+F\).*?\.build\(\);)", src, re.S)
    block = m.group(1)
    new_block = block
    for (bone, target, time), vec in touched.items():
        cm = re.search(rf'\.addAnimation\("{bone}",\s*new AnimationChannel\(AnimationChannel\.Targets\.{target},'
                       rf'(.*?)\)\)(?=\s*(?:\.addAnimation|\s*\.build))', new_block, re.S)
        channel = cm.group(1)
        new_channel = channel
        for km in re.finditer(r'new Keyframe\(([\d.]+)F,\s*KeyframeAnimations\.(degreeVec|posVec)\(([^)]*)\)', channel):
            if abs(float(km.group(1)) - time) < 1e-4:
                repl = f"new Keyframe({km.group(1)}F, KeyframeAnimations.{km.group(2)}({fmt(vec[0])}, {fmt(vec[1])}, {fmt(vec[2])})"
                new_channel = new_channel.replace(km.group(0), repl)
                break
        new_block = new_block.replace(channel, new_channel)
    src = src.replace(block, new_block)
    with open(path, 'w', encoding='utf-8') as f:
        f.write(src)

# --------------------------------------------------------------------------- main
def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('command', choices=['scan', 'pose', 'optimize'])
    ap.add_argument('--model', required=True, help='path to the *Model.java (LayerDefinition)')
    ap.add_argument('--anim', required=True, dest='anim_path', help='path to the *Animation.java')
    ap.add_argument('--name', required=True, help='AnimationDefinition field name')
    ap.add_argument('--bones', help='restrict clip check to these bones (comma-separated)')
    ap.add_argument('--step', type=float, default=0.02)
    ap.add_argument('--threshold', type=float, default=0.5, help='report windows deeper than this')
    ap.add_argument('--time', type=float, help='pose: timestamp to inspect')
    ap.add_argument('--window', help='optimize: t0:t1 to clear')
    ap.add_argument('--slots', help='optimize: bone@time:x|y|z|px|py|pz, comma-separated')
    ap.add_argument('--mirror', help="optimize: twin map like 'arm2=arm,wing2=wing' (edit right, mirror left)")
    ap.add_argument('--range', type=float, default=45.0, help='optimize: search +/- around original value')
    ap.add_argument('--rounds', type=int, default=6)
    ap.add_argument('--write', action='store_true', help='optimize: write results back into the .java')
    args = ap.parse_args()

    with open(args.model, encoding='utf-8') as f:
        bones = parse_model(f.read())
    with open(args.anim_path, encoding='utf-8') as f:
        length, anims = parse_anim(f.read(), args.name)
    rig = Rig(bones, anims)

    if args.command == 'scan':
        cmd_scan(rig, length, args)
    elif args.command == 'pose':
        if args.time is None:
            sys.exit('--time required for pose')
        cmd_pose(rig, length, args)
    else:
        if not (args.window and args.slots):
            sys.exit('--window and --slots required for optimize')
        cmd_optimize(rig, length, args)

if __name__ == '__main__':
    main()
