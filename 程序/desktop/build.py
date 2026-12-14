"""Build the standalone Java 8 player using the game's two ROMs and shared UI."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
import zipfile

HERE = Path(__file__).resolve().parent
SRC = HERE.parent
sys.dont_write_bytecode = True
sys.path.insert(0, str(SRC))
from rebuild import compile_maps


def desktop_ui():
    """Extract the non-Logisim portions in a temporary source tree."""
    text = (SRC / "Console.java").read_text(encoding="utf-8-sig")

    def span(start, end):
        a = text.index(start)
        return text[a:text.index(end, a)]

    state = span("    private static final int[] CARD_X", "    static State state(")
    state = state.replace(" implements InstanceData", "").replace("private HashSet", "HashSet")
    state = state.replace("        void push(int key)", """        int nextKey() { return fifo.isEmpty() ? 0 : fifo.peekFirst(); }
        void push(int key)""")
    hit = span("        private static int hit(", "        public void mousePressed(")
    key = span("        static int key(", "        public void keyPressed(")
    return (
        "package echo;\n" + span("import java.awt.*;", "/**")
        + "final class Console {\n" + state + hit.replace("private static", "static")
        + key + text[text.index("    private static final class Art"):]
    )


def compile_java(args, cwd, *sources):
    subprocess.run([args.javac, "--release", "8", "-Xlint:-options", "-encoding", "UTF-8",
                    "-cp", "classes", "-d", "classes", *sources], cwd=cwd, check=True)


def entries(tmp):
    maps, board = compile_maps()
    terrain = (SRC / "关卡.hex").read_text(encoding="ascii").split()
    if terrain != ["v2.0", "raw", *maps]:
        raise ValueError("关卡.hex 与 levels.json 不一致")
    yield "META-INF/MANIFEST.MF", b"Manifest-Version: 1.0\r\nMain-Class: echo.Desktop\r\n\r\n"
    yield "META-INF/LICENSE", (SRC.parent / "LICENSE").read_bytes()
    yield "cpu.hex", (SRC / "时序回响.hex").read_bytes()
    yield "maps.hex", (SRC / "关卡.hex").read_bytes()
    yield "art/board.txt", board
    for asset in sorted((SRC / "art").glob("*.png")):
        yield "art/" + asset.name, asset.read_bytes()
    for part in sorted((tmp / "classes" / "echo").glob("*.class")):
        yield "echo/" + part.name, part.read_bytes()


def test(args, tmp, jar):
    source = (SRC / "测试" / "RealCircuit.java").read_text(encoding="utf-8-sig")
    fixtures = re.findall(r'new Route\("([LRUD]+)", "([LRUD]+)", "([LRUD]+)",[^\n]*\n\s*"([0-9a-f ]+)"', source)
    if len(fixtures) != 10:
        raise ValueError("Expected 10 test routes")
    rows = [f"{a+b+c} {frames}" for a, b, c, frames in fixtures]
    (tmp / "routes.txt").write_text("\n".join(rows), encoding="ascii")
    # Compile tests separately. The classpath gives priority to the packaged player.
    compile_java(args, tmp, str(HERE / "DesktopTest.java"))
    subprocess.run([args.java, "-Djava.awt.headless=true", "-cp", str(jar) + os.pathsep + "classes",
                    "echo.DesktopTest", "routes.txt"], cwd=tmp, check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=Path("EchoTick.jar"))
    parser.add_argument("--javac", default="javac", help="javac supporting --release 8")
    parser.add_argument("--java", default="java")
    parser.add_argument("--test", action="store_true", help="Play the ten routes in offscreen Swing")
    args = parser.parse_args()
    path = args.output.resolve()
    if path.suffix.lower() != ".jar":
        parser.error("--output must end in .jar")
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=path.parent) as folder:
        tmp = Path(folder)
        (tmp / "classes").mkdir()
        (tmp / "Console.java").write_text(desktop_ui(), encoding="utf-8")
        compile_java(args, tmp, "Console.java", str(HERE / "Desktop.java"), str(HERE / "Rv32.java"))
        jar = tmp / "EchoTick.jar"
        with zipfile.ZipFile(jar, "w") as archive:
            for name, payload in entries(tmp):
                item = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
                item.create_system = 3
                item.external_attr = 0o100644 << 16
                archive.writestr(item, payload, compress_type=zipfile.ZIP_DEFLATED)
        if args.test:
            test(args, tmp, jar)
        # Windows can keep a new JAR locked briefly after the test JVM exits.
        for delay in (0.1, 0.2, 0.4, 0.8, 1.6, None):
            try:
                jar.replace(path)
                break
            except PermissionError as exc:
                if delay is None or getattr(exc, "winerror", None) != 32:
                    raise
                time.sleep(delay)
        print("Built", path)


if __name__ == "__main__":
    main()
