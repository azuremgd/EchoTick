"""将 EchoTick 的顶层和地址译码接到本地提供的兼容单周期电路。Python 3.9+。"""

import argparse
import hashlib
from pathlib import Path
import re
import xml.etree.ElementTree as ET
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
CPU = "◇单周期+单级中断"
DRIVER = "cs3410.jar"
DRIVER_SHA256 = "a2005466bd27583efdde3a823b9e5812fa9d3f152f248ed788fbcbb7b3ed1f28"
CONTROL = ("◆单周期硬布线控制器", "◇运算控制器自动生成", "◇控制信号自动生成",
           "◆ALU", "◆Regifile", CPU)


def inputs(base, driver):
    """只读取指定的两项，不展开 ZIP，也不执行输入文件中的任何代码。"""
    if base.suffix.lower() != ".zip":
        return base.read_bytes(), (driver or base.with_name(DRIVER)).read_bytes()

    with zipfile.ZipFile(base) as archive:
        def member(suffix, limit):
            entries = [f for f in archive.infolist() if f.filename.lower().endswith(suffix)]
            if len(entries) != 1 or entries[0].file_size > limit:
                raise ValueError(f"ZIP 中应只有一个兼容的 {suffix} 文件")
            return archive.read(entries[0])

        circuit = member(".circ", 8 * 1024 * 1024)
        jar = driver.read_bytes() if driver else member(DRIVER, 1024 * 1024)
        return circuit, jar


def one(parent, selector):
    items = parent.findall(selector)
    if len(items) != 1:
        raise ValueError(f"电路接口不匹配，预期一个 {selector}")
    return items[0]


def load_rom(cpu, name, bits, filename):
    data = (ROOT / "程序" / filename).read_text(encoding="ascii").split()
    words = data[2:]
    if (data[:2] != ["v2.0", "raw"] or not 0 < len(words) <= 1 << bits
            or any(not re.fullmatch("[0-9a-fA-F]{8}", w) for w in words)):
        raise ValueError(f"ROM 格式或长度不正确：{filename}")
    rom = one(cpu, f"comp[@name='ROM']/a[@name='label'][@val='{name}']/..")
    if (one(rom, "a[@name='addrWidth']").get("val") != str(bits)
            or one(rom, "a[@name='dataWidth']").get("val") != "32"):
        raise ValueError(f"{name} 位宽不匹配")
    lines = [" ".join(words[i:i+8]) for i in range(0, len(words), 8)]
    one(rom, "a[@name='contents']").text = f"addr/data: {bits} 32\n" + "\n".join(lines) + "\n"


def assemble(data):
    if b"<!DOCTYPE" in data.upper():
        raise ValueError("不支持含 DTD 的电路")
    project = ET.fromstring(data)
    patch = ET.parse(HERE / "overlay.xml").getroot()
    main = one(project, "main")
    top = one(patch, "circuit")
    old = one(project, f"circuit[@name='{main.get('name')}']")
    label = one(old, f"comp[@name='{CPU}']/a[@name='label']").get("val", "")
    if label.endswith(" CPU"):
        one(top, f"comp[@name='{CPU}']/a[@name='label']").set("val", "RV32  /  " + label[:-4])

    libs = project.findall("lib")
    if ([e.get("name") for e in libs] != list("01234567")
            or libs[7].get("desc") != "jar#cs3410.jar#edu.cornell.cs3410.Components"
            or any(not e.get("desc", "").startswith("#") for e in libs[:7])):
        raise ValueError("基础工程的 Logisim 元件库布局不兼容")

    # 仅保留本地的 CPU 及其子电路。原顶层和其他未用的电路不进入输出。
    blocks = [one(project, f"circuit[@name='{name}']") for name in CONTROL]
    for item in project.findall("circuit"):
        project.remove(item)
    project.insert(list(project).index(main), one(patch, "lib"))
    main.set("name", top.get("name"))
    project.extend([top, *blocks])
    cpu = blocks[-1]
    # 将原数据读总线接入 RAM / 键盘 / 关卡 ROM 选择器，并增加按键端口。
    cpu.remove(one(cpu, "wire[@from='(1440,890)'][@to='(1650,890)']"))
    one(cpu, "appear").extend(one(patch, "ports"))
    cpu.extend(one(patch, "peripherals"))
    load_rom(cpu, "指令存储器", 10, "时序回响.hex")
    load_rom(cpu, "关卡存储器", 12, "关卡.hex")
    for node in (top, cpu):
        ET.indent(node, space="  ", level=1)
    cpu.tail = "\n"
    return ET.tostring(project, encoding="utf-8", xml_declaration=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", type=Path, help="可信的基础 .circ 或含电路与配套元件的 ZIP")
    parser.add_argument("--cs3410", type=Path, help="单独提供配套的寄存器元件库")
    args = parser.parse_args()
    try:
        circuit, jar = inputs(args.base, args.cs3410)
        if hashlib.sha256(jar).hexdigest() != DRIVER_SHA256:
            raise ValueError("cs3410.jar 与已验证的版本不一致")
        outputs = {ROOT / "时序回响.circ": assemble(circuit), ROOT / DRIVER: jar}
        for path, data in outputs.items():
            if path.is_symlink() or (path.exists() and path.read_bytes() != data):
                raise ValueError(f"{path.name} 已存在且无法安全覆盖，请先备份并移开")
        for path, data in outputs.items():
            if not path.exists():
                with path.open("xb") as stream:
                    stream.write(data)
            print(path.name, hashlib.sha256(data).hexdigest())
    except (OSError, ValueError, ET.ParseError, zipfile.BadZipFile) as exc:
        parser.error(str(exc))


if __name__ == "__main__":
    main()
