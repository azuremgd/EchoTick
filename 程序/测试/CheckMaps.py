"""独立检查关卡 HEX 和设计规则。离线枚举与实际电路仿真分开运行。

把本体位置、分身位置和待用的录制序列合为一个状态。忽略步数上限、
撤销和重开。只在回放结束后核对“出口已不可达”提示是否与可达性一致。
"""

from collections import deque, defaultdict, Counter
from pathlib import Path
import functools
import json

ROOT = Path(__file__).resolve().parents[1]


def pos(t):
    return t[1] * 16 + t[0]


class Map:
    def __init__(self, title, n, S, E, spans, stairs, pads, doors, bridges, traps, port, walls):
        self.title, self.n, self.S, self.E = title, n, pos(S), pos(E)

        self.square = set(y * 16 + x for y, l, r in spans for x in range(l, r + 1))
        self.stairs = {}
        for x, i, j in stairs:
            a, b = 16 * i + x, 16 * j + x
            assert a in self.square and b in self.square and i < j
            self.stairs[a, "D"] = b
            self.stairs[b, "U"] = a
        self.pads = {pos(q): 1 << i for i, ch in enumerate("AB") for q in pads.get(ch, [])}
        self.gates = {pos(q): 1 << i for i, ch in enumerate("AB") for q in doors.get(ch, [])}
        self.bridge = {pos(q): 1 << i for i, ch in enumerate("AB") for q in bridges.get(ch, [])}
        self.trap = {pos(q): 1 << i for i, ch in enumerate("AB") for q in traps.get(ch, [])}
        self.port = {pos(q): pos(port[1 - i]) for i, q in enumerate(port)}
        self.walls = set(pos(q) for q in walls)
        allthings = [self.S, self.E, *self.pads, *self.gates, *self.trap, *self.bridge, *self.port]
        assert len(allthings) == len(set(allthings)), (self.title, allthings)
        assert all(q in self.square for q in allthings), self.title
        assert not set(q for q, d in self.stairs).intersection([*self.trap, *self.bridge])
        assert not set(self.trap).intersection(self.bridge)
        for p in self.square:
            assert p >= 0 and p < 144

    def mask(self, p, g=-1):
        return self.pads.get(p, 0) | self.pads.get(g, 0)

    @functools.lru_cache(None)
    def settle(self, p, mask):
        if p < 0:
            return p
        orig = p
        while p < 144:
            if (
                p in self.square
                and not self.trap.get(p, 0) & mask
                and (p not in self.bridge or self.bridge[p] & mask)
            ):
                if p in self.gates and not self.gates[p] & mask and p != orig:
                    return -2
                return self.port.get(p, p) if p != orig else p
            p += 16
        return -2

    @functools.lru_cache(None)
    def move(self, p, k, m):
        if p < 0 or not k:
            return p
        if k in "UD":
            q = self.stairs.get((p, k), p)
        elif k == "L":
            q = p - 1 if p % 16 else p
        elif k == "R":
            q = p + 1 if p % 16 < 15 else p
        else:
            raise Exception()
        if q == p or q in self.walls or (q in self.gates and not m & self.gates[q]):
            return p
        return self.settle(self.port.get(q, q), m)

    @functools.lru_cache(None)
    def step(self, p, g, k, h, spawn=False):
        m = self.mask(p, g)
        a, b = self.move(p, k, m), self.move(g, h, m)
        if a == p or min(a, b) < -1:
            return None
        if spawn:
            b = self.S
        if a == b or (a == g and b == p):
            return None
        for j in range(4):
            nm = self.mask(a, b)
            if nm == m:
                break
            m = nm
            a, b = self.settle(a, m), self.settle(b, m)
            if min(a, b) < -1 or a == b:
                return None
        if a == g and b == p:
            return None
        return a, b

    def solo(self):
        Q = deque([(self.S, "")])
        seen = {self.S}
        while Q:
            p, s = Q.popleft()
            if p == self.E:
                return s
            for k in "LRUD":
                r = self.step(p, -1, k, "")
                if r and r[0] not in seen:
                    Q.append((r[0], s + k))
                    seen.add(r[0])

    def flush(self):
        self.move.cache_clear()
        self.settle.cache_clear()
        self.step.cache_clear()


maps = json.loads((ROOT / "levels.json").read_text(encoding="utf-8"))
rom = [int(x, 16) for x in (ROOT / "关卡.hex").read_text().split()[2:]]
totals = Counter()


def test(l):
    n = l["n"]
    page = rom[256 * (l["id"] - 1) : 256 * l["id"]]
    chk = Map(**{k: v for k, v in l.items() if k != "id"})
    assert page[160:164] == [chk.S, n, chk.E, 1 << (l["id"] - 1)]
    assert chk.solo() is None

    # 下方直接按机器字位段读取地形，与上面按平台坐标解释的结果比对。
    def resolve(p, m):
        w = page[p]
        return (w >> (8 if w >> 16 & m else 0)) & 255

    def goto(p, k, m):
        if p < 0 or not k:
            return p
        if k == "U" or k == "D":
            return p + (-16 if k == "U" else 16) * ((page[p] >> (22 if k == "U" else 25)) & 7)
        if (p % 16 == 0 and k == "L") or (p % 16 == 15 and k == "R"):
            return p
        t = p + (1 if k == "R" else -1)
        gate = page[t] >> 18 & 3
        if gate and not gate & m:
            return p
        dest = resolve(t, m)
        return p if dest == 253 else dest

    def mask(p, g):
        return (page[p] | page[g]) >> 20 & 3

    def nextstate(p, g, k, h, spawn):
        m = mask(p, g)
        a = goto(p, k, m)
        if a == p or a == 254:
            return
        b = page[160] if spawn else goto(g, h, m)
        if b == 254 or a == b or (a == g and b == p):
            return
        for _ in range(12):
            nm = mask(a, b)
            if nm == m:
                break
            m = nm
            if page[a] >> 28 & 1:
                a = resolve(a, m)
            if page[b] >> 28 & 1:
                b = resolve(b, m)
            if a == 254 or b == 254 or a == b:
                return
        else:
            raise AssertionError("loop")
        if a == g and b == p:
            return
        return a, b

    start = (chk.S, -1, "")
    agenda = deque([start])
    seen = {start}
    distance = {start: 0}
    edges = defaultdict(set)
    warn = set()
    esc = set()
    moves = 0
    while agenda:
        p, g, q = st = agenda.popleft()
        if p == chk.E:
            esc.add(st)
            continue

        def field(i):
            return (page[164 + i // 2] >> (16 * (i % 2))) & 65535

        if not q and g != -1 and not (field(p) & (1 << (field(g) >> 12))):
            warn.add(st)
        for k in "LRUD":
            assert mask(p, g) == chk.mask(p, g)
            args = p, g, k, q[:1] if g != -1 else "", g == -1 and len(q) + 1 == n
            baseline = chk.step(*args)
            actual = nextstate(*args)
            moves += 1
            assert baseline == actual, (l["id"], args, baseline, actual)
            if not baseline:
                continue
            st2 = (*baseline, q + k if g == -1 else q[1:])
            edges[st2].add(st)
            if st2 in seen:
                continue
            seen.add(st2)
            distance[st2] = distance[st] + 1
            agenda.append(st2)
    best = min(distance[st] for st in esc)
    assert best == [14, 20, 20, 22, 21, 19, 18, 24, 20, 25][l["id"] - 1]
    todo = list(esc)
    while todo:
        t = todo.pop()
        for st in edges[t] - esc:
            esc.add(st)
            todo.append(st)
    assert not (warn & esc), ("false positives", l["id"], list(warn & esc)[:3])
    stuck = {st for st in seen - esc if not st[2] and st[1] != -1}
    assert warn == stuck
    print(
        l["id"],
        l["title"],
        "optimal",
        best,
        "states",
        len(seen),
        "checks",
        moves,
        "warning",
        len(warn),
        "of",
        len(stuck),
        "false",
        len(warn & esc),
    )
    totals.update(
        states=len(seen), moves=moves, warning=len(warn), stuck=len(stuck), false=len(warn & esc)
    )
    chk.flush()


if not __debug__:
    raise RuntimeError("请使用普通 Python 运行，勿使用 -O")
for l in maps:
    test(l)
print("Map logic vs. design:", dict(totals))
