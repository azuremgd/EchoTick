"""《时序回响》离线重建。默认不写工程，--write 才更新生成物。"""
from pathlib import Path
import argparse
import json
import os
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
CIRCUIT = ROOT / '时序回响.circ'



# 地形编译与连通性标记，不读取测试路线。物体坐标是所在格，不是脚下的平台像素。
W, H = 16, 10
WALL, PIT = 253, 254


def index(point):
    x, y = point
    assert 0 <= x < W and 0 <= y < H
    return W*y + x


def encode_level(level):
    """每关 256 个字。预计算同列重力和一跳传送，以支持单周期 CPU。"""
    n, ident = level['n'], level['id']
    assert 1 <= n <= 10
    start, end = index(level['S']), index(level['E'])
    floor = {index((x, y)) for y, left, right in level['spans'] for x in range(left, right+1)}
    wall = {index(xy) for xy in level['walls']}
    assert not floor & wall
    up, down = {}, {}
    for x, y, z in level['stairs']:
        a, b = index((x,y)), index((x,z))
        assert 0 < z-y <= 7 and a in floor and b in floor
        assert a not in down and b not in up
        up[b], down[a] = z-y, z-y
    marks = ['.'] * (W*H)

    def mark(p, ch):
        assert marks[p] == '.' and p in floor
        marks[p] = ch

    mark(start, 'S')
    mark(end, 'E')
    pair = list(map(index, level['port']))
    assert len(pair) in (0, 2)
    port = dict(zip(pair, reversed(pair)))
    for j in pair:
        mark(j, 'X')

    def group(name, symbols):
        obj = {}
        for letter, points in level[name].items():
            for xy in points:
                p = index(xy)
                mark(p, symbols[letter])
                obj[p] = {'A': 1, 'B': 2}[letter]
        return obj

    pads = group('pads', {'A':'a', 'B':'b'})
    gates = group('doors', {'A':'A', 'B':'B'})
    bridges = group('bridges', {'A':'=', 'B':'+'})
    traps = group('traps', {'A':'v'})
    moving = set(bridges) | set(traps)
    assert not (set(up) | set(down)) & (set(port) | moving | set(gates))

    def landing(j, mask):
        if j in wall:
            return WALL
        for p in range(j, W*H, W):
            if p not in floor or traps.get(p,0) & mask:
                continue
            if p in bridges and not bridges[p] & mask:
                continue
            # 平移进门前由 CPU 判断门锁。门框已被角色占据时允许离开。
            if p != j and p in gates and not gates[p] & mask:
                return PIT
            return port.get(p, p)
        return PIT

    def support(p, mask):
        # 仅因失去支撑才重新落下。站在传送门上不会反复传送。
        return landing(p, mask) if p in moving else p

    def moves_after_replay(p, g, mask):
        choices = []
        if p % W:
            choices.append(p-1)
        if p % W < W-1:
            choices.append(p+1)
        if p in up:
            choices.append(p - up[p]*W)
        if p in down:
            choices.append(p + down[p]*W)
        for q in choices:
            if q in gates and not gates[q] & mask:
                continue
            a, b = landing(q, mask), g
            while a in floor and b in floor and a != b:
                m = pads.get(a, 0) | pads.get(b, 0)
                pair = support(a, m), support(b, m)
                if pair == (a, b):
                    if pair != (g, p):
                        yield pair
                    break
                a, b = pair

    # 回放完后，未来的通路只取决于两人的位置。对所有稳定位置对建立
    # 反向边，从出口标出有路可走的位置对。分身可能挡路，也可能继续下落。
    # 只保留是否连通这一位，不存方向、步数和路线，且不干预移动或胜负。
    reverse, good = {}, set()
    for p in floor:
        for g in floor:
            m = pads.get(p,0) | pads.get(g,0)
            if p == g or support(p,m) != p or support(g,m) != g:
                continue
            if p == end:
                good.add((p,g))
            else:
                for target in moves_after_replay(p,g,m):
                    reverse.setdefault(target,set()).add((p,g))
    todo = list(good)
    while todo:
        for pair in reverse.get(todo.pop(),set()) - good:
            good.add(pair)
            todo.append(pair)
    # 同一列连通性相同的分身位置共享一类。每格的高 4 位为分身类别，
    # 低 12 位给出本体站在此格时，哪些分身类别令出口可达。
    classes, kind = {}, {}
    for g in sorted(floor):
        col = frozenset(p for p in floor if (p,g) in good)
        kind[g] = classes.setdefault(col, len(classes))
    if len(classes) > 12:
        raise ValueError('关卡 %d 的出口连通性超出每格 12 位容量' % ident)
    page = [0]*256
    for j in range(W*H):
        # 落点由至多一种机关控制。若新地图违反假设，明确报错，避免静默串位。
        dest = [landing(j, mask) for mask in range(4)]
        channel = next((c for c in (0,1,2) if all(dest[m]==dest[m & c] for m in range(4))), None)
        if channel is None:
            raise ValueError('关卡 %d 的格 %d 有两个独立变动落点' % (ident,j))
        word = dest[0] | (dest[channel]<<8) | (channel<<16)
        word |= gates.get(j,0)<<18 | pads.get(j,0)<<20
        word |= up.get(j,0)<<22 | down.get(j,0)<<25 | int(j in moving)<<28
        if j in floor:
            bits = sum(1 << i for col, i in classes.items() if j in col)
            page[164 + j//2] |= (kind[j]<<12 | bits) << (16*(j%2))
        page[j] = word
    page[160:164] = [start, n, end, 1 << (ident-1)]
    return page, '%s|%d|%s' % (level['title'], n, ''.join(marks))


def compile_maps():
    levels = json.loads((HERE/'levels.json').read_text(encoding='utf-8-sig'))
    assert [l['id'] for l in levels] == list(range(1,11))
    memory, visual = [], []
    for level in levels:
        page, line = encode_level(level)
        memory.extend(page)
        visual.append(line)
    return ['%08x' % x for x in memory], ('\n'.join(visual)+'\n').encode('utf8')


def words(path):
    return path.read_text(encoding='ascii').split()


def assemble(args, work):
    shutil.copyfile(args.rars.resolve(), work/'rars.jar')
    shutil.copyfile(HERE/'时序回响.asm', work/'echo.asm')
    subprocess.run([args.java, '-Dfile.encoding=UTF-8', '-jar', 'rars.jar', 'nc', 'a', 'ae1',
                    'mc', 'CompactDataAtZero', 'dump', '.text', 'HexText', 'echo.words',
                    'echo.asm'], cwd=work, check=True)
    code = words(work/'echo.words')
    assert 120 <= len(code) <= 1024
    return code


def atomic(path, data):
    tmp = path.with_suffix(path.suffix + '.new')
    tmp.write_bytes(data)
    tmp.replace(path)


def check_rom(args, work, maps):
    obj = ET.parse(CIRCUIT) if CIRCUIT.is_file() else None
    if obj is not None:
        cpu = obj.find(".//circuit[@name='◇单周期+单级中断']")
        if cpu is None:
            raise ValueError('未找到匹配的单周期 CPU，不能写入该电路')
    code = assemble(args, work) if args.rars else words(HERE/'时序回响.hex')[2:]
    for label, bits, data, name in [('指令存储器',10,code,'时序回响.hex'), ('关卡存储器',12,maps,'关卡.hex')]:
        raw = ('v2.0 raw\n' + '\n'.join(data) + '\n').encode('ascii')
        if args.write:
            atomic(HERE/name, raw)
        if (HERE/name).read_bytes().replace(b'\r\n',b'\n') != raw:
            raise ValueError(name + ' 与源码不同，请检查后用 --write 更新')
        if obj is not None:
            target, = (r for r in cpu.findall("comp[@name='ROM']") if
                       r.find("a[@name='label']").get('val') == label)
            contents = target.find("a[@name='contents']")
            if args.write:
                contents.text = 'addr/data: %d 32\n' % bits + '\n'.join(
                    ' '.join(data[k:k+8]) for k in range(0,len(data),8)) + '\n'
            if contents.text.splitlines()[0] != 'addr/data: %d 32' % bits or contents.text.split()[3:] != data:
                raise ValueError(label + ' 与 HEX 不同，请检查后用 --write 更新')
        print(label, len(data), '/', 1 << bits, 'words OK')
    if obj is None:
        print('无本地电路，只校验 HEX，跳过电路内部 ROM。')
    elif args.write:
        atomic(CIRCUIT, ET.tostring(obj.getroot(), encoding='utf-8', xml_declaration=True))


def panel(args, work, visual):
    jar = ROOT/'EchoCircuit.jar'
    files = {'art/'+p.name: p.read_bytes() for p in sorted((HERE/'art').glob('*.png'))}
    files['art/board.txt'] = visual
    files['META-INF/LICENSE'] = (ROOT/'LICENSE').read_bytes()
    if args.panel:
        with zipfile.ZipFile(args.panel) as src, zipfile.ZipFile(work/'api.jar','w') as out:
            for name in src.namelist():
                if name.endswith('.class'):
                    out.writestr(name,src.read(name))
        shutil.copyfile(HERE/'Console.java',work/'Console.java')
        subprocess.run([args.javac,'--release','8','-Xlint:-options','-encoding','UTF-8',
                        '-cp','api.jar','-d','classes','Console.java'],cwd=work,check=True)
        for c in sorted((work/'classes'/'echo').glob('*.class')):
            files[c.relative_to(work/'classes').as_posix()] = c.read_bytes()
        if args.write:
            with zipfile.ZipFile(work/'EchoCircuit.jar','w',zipfile.ZIP_DEFLATED) as z:
                for name, content in files.items():
                    z.writestr(name,content)
            atomic(jar,(work/'EchoCircuit.jar').read_bytes())
    with zipfile.ZipFile(jar) as z:
        assert z.testzip() is None and 'echo/Console.class' in z.namelist()
        for name,data in files.items():
            if z.read(name) != data:
                raise ValueError('外设不一致 ' + name)
    print('EchoCircuit.jar OK')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--test',choices=['smoke','full','live'], help='用真实 Logisim 引擎回归，需同时指定 --panel')
    parser.add_argument('--shots',type=Path,help='可选的截图输出文件夹')
    parser.add_argument('--rars', type=Path, help='RARS 汇编器的 JAR 路径')
    parser.add_argument('--java',default='java')
    parser.add_argument('--panel',type=Path,help='Logisim 2.15.0.2 的 EXE 或 JAR 路径')
    parser.add_argument('--javac',default='javac',help='支持 --release 8 的 javac.exe')
    parser.add_argument('--write',action='store_true',help='更新对应 ROM、HEX 与外设，先关闭工程')
    args = parser.parse_args()
    if args.test and not args.panel:
        parser.error('--test 需要指定 --panel')
    if args.test and (not CIRCUIT.is_file() or not (ROOT/'cs3410.jar').is_file()):
        parser.error('请先按 logisim/README.md 在本地拼装电路并提供寄存器库')
    if args.write and not (args.rars or args.panel):
        parser.error('--write 要求提供 --rars 或 --panel')
    maps, visual = compile_maps()
    with tempfile.TemporaryDirectory() as tmp:
        work = Path(tmp)
        check_rom(args,work,maps)
        if args.panel or (ROOT/'EchoCircuit.jar').is_file():
            panel(args,work,visual)
        else:
            print('无本地面板 JAR，跳过外设校验。')
        if args.test:
            live = args.test == 'live'
            sources = ['RealCircuit.java'] + (['LiveClock.java'] if live else [])
            for name in sources:
                shutil.copyfile(HERE/'测试'/name,work/name)
            subprocess.run([args.javac,'--release','8','-Xlint:-options','-encoding','UTF-8',
                            '-cp','api.jar','-d','.']+sources,cwd=work,check=True)
            target = str(args.shots.resolve()) if args.shots else '-'
            command = [args.java,'-Djava.awt.headless='+('false' if live else 'true'),'-Xmx768m',
                       '-cp',str(work)+os.pathsep+str(args.panel.resolve()),
                       'LiveClock' if live else 'RealCircuit',str(CIRCUIT),target]
            if not live:
                command.append(args.test)
            subprocess.run(command,cwd=ROOT,check=True)
