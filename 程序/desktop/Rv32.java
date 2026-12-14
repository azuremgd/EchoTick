package echo;

import java.io.InputStream;
import java.util.Scanner;

/** 游戏 ROM 使用的 RV32I 子集。PC 和访存地址的单位是字节，寄存器为 32 位。 */
final class Rv32 {
    private final int[] code = readRom("cpu.hex"), maps = readRom("maps.hex");
    private final int[] regs = new int[32], ram = new int[4096];
    private int pc;
    private final Console.State io;

    Rv32(Console.State io) {
        this.io = io;
        runUntilInput();
    }

    private static int[] readRom(String path) {
        InputStream file = Rv32.class.getResourceAsStream("/" + path);
        if (file == null) throw new IllegalStateException("Missing ROM " + path);
        try (Scanner s = new Scanner(file, "US-ASCII")) {
            if (!s.nextLine().trim().equals("v2.0 raw")) throw new IllegalArgumentException(path);
            int[] words = new int[4096];
            int n = 0;
            while (s.hasNext()) words[n++] = Integer.parseUnsignedInt(s.next(), 16);
            return java.util.Arrays.copyOf(words, n);
        }
    }

    private int load(int addr) {
        if ((addr & 3) != 0) throw new IllegalStateException("Unaligned load " + addr);
        if (addr >= 0 && addr < 0x4000) return ram[addr >>> 2];
        if (addr >= 0xc000 && addr < 0xc000 + 4 * maps.length) return maps[(addr - 0xc000) >>> 2];
        throw new IllegalStateException("Invalid load " + addr);
    }

    // 读空的按键队列时暂停在这条 LW。下次用户输入后继续，不在 UI 线程空转。
    void runUntilInput() {
        for (int budget = 100000; budget > 0; budget--) {
            if ((pc & 3) != 0) throw new IllegalStateException("Unaligned PC " + pc);
            int w = code[pc >>> 2];
            int rd = w >>> 7 & 31, f = w >>> 12 & 7, top = w >>> 25;
            int a = regs[w >>> 15 & 31], b = regs[w >>> 20 & 31], imm = w >> 20;
            int next = pc + 4;
            switch (w & 127) {
                case 0x03: { // LW
                    if (f != 2) throw unsupported(w);
                    int addr = a + imm;
                    if (addr == 0x4000) {
                        if (io.nextKey() == 0) return;
                        regs[rd] = io.nextKey();
                    } else regs[rd] = load(addr);
                    break;
                }
                case 0x23: { // SW
                    int addr = a + ((w >> 25) << 5 | rd);
                    if (f != 2 || (addr & 3) != 0 || addr < 0 || addr >= 0x4000)
                        throw unsupported(w);
                    ram[addr >>> 2] = b;
                    break;
                }
                case 0x13:
                    if (f == 0) regs[rd] = a + imm;
                    else if (f == 7) regs[rd] = a & imm;
                    else if (f == 1 && top == 0) regs[rd] = a << imm;
                    else if (f == 5 && top == 0) regs[rd] = a >>> imm;
                    else throw unsupported(w);
                    break;
                case 0x33:
                    if (f == 0 && top == 0) regs[rd] = a + b;
                    else if (f == 0 && top == 32) regs[rd] = a - b;
                    else if (f == 6 && top == 0) regs[rd] = a | b;
                    else if (f == 7 && top == 0) regs[rd] = a & b;
                    else throw unsupported(w);
                    break;
                case 0x63: // BEQ / BNE
                    if (f > 1) throw unsupported(w);
                    if ((a == b) == (f == 0))
                        next = pc + ((w >> 31) << 12 | (w & 0x80) << 4
                                   | (w >>> 20 & 0x7e0) | (w >>> 7 & 0x1e));
                    break;
                case 0x6f: // JAL
                    regs[rd] = next;
                    next = pc + ((w >> 31) << 20 | (w & 0xff000)
                               | (w >>> 9 & 0x800) | (w >>> 20 & 0x7fe));
                    break;
                case 0x67: // JALR
                    if (f != 0) throw unsupported(w);
                    regs[rd] = next;
                    next = (a + imm) & ~1;
                    break;
                case 0x73:
                    if (w != 0x73 || regs[17] != 34) throw unsupported(w);
                    io.output(regs[10]);
                    break;
                default: throw unsupported(w);
            }
            regs[0] = 0;
            pc = next;
        }
        throw new IllegalStateException("Game did not return to input polling");
    }

    private IllegalStateException unsupported(int w) {
        return new IllegalStateException(String.format("Unsupported instruction %08x at %08x", w, pc));
    }
}
