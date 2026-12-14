package echo;

import java.awt.*;
import java.awt.event.*;
import javax.swing.*;

/** Swing 负责输入和缩放。菜单、回放、判定与计分沿用电路版的 ROM。 */
public final class Desktop extends JPanel {
    private static final int WIDTH = 1152, HEIGHT = 648;
    private Console.State io;
    private Rv32 cpu;

    Desktop() {
        setBackground(new Color(0x080e1b));
        setPreferredSize(new Dimension(WIDTH, HEIGHT));
        setFocusable(true);
        reset();
        addFocusListener(new FocusAdapter() {
            public void focusLost(FocusEvent e) {
                io.down.clear();
                io.held = 0;
                repaint();
            }
        });
        addKeyListener(new KeyAdapter() {
            public void keyPressed(KeyEvent e) {
                if (e.isAltDown() || e.isControlDown() || e.isMetaDown()) return;
                int key = Console.key(e.getKeyCode());
                if (key != 0 && io.down.add(key)) send(key);
            }
            public void keyReleased(KeyEvent e) {
                io.down.remove(Console.key(e.getKeyCode()));
                repaint();
            }
        });
        addMouseListener(new MouseAdapter() {
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (!SwingUtilities.isLeftMouseButton(e) || io.held != 0) return;
                double s = scale();
                int x = (int)Math.floor((e.getX() - getWidth() / 2.0) / s + WIDTH / 2);
                int y = (int)Math.floor((e.getY() - getHeight() / 2.0) / s + HEIGHT / 2);
                if (x < 0 || y < 0 || x >= WIDTH || y >= HEIGHT) return;
                int mode = io.word[0] & 15;
                if (mode == 0 && x >= 1000 && y < 54) reset();
                else {
                    io.held = Console.hit(mode, x, y);
                    if (io.held != 0) send(io.held);
                }
            }
            public void mouseReleased(MouseEvent e) {
                io.held = 0;
                repaint();
            }
        });
    }

    private void reset() {
        io = new Console.State();
        cpu = new Rv32(io);
        repaint();
    }
    private void send(int key) {
        io.push(key);
        cpu.runUntilInput();
        repaint();
    }
    int[] display() { return io.word.clone(); }

    private double scale() {
        return Math.min(getWidth() / (double)WIDTH, getHeight() / (double)HEIGHT);
    }
    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        double s = scale();
        Graphics2D gfx = (Graphics2D)g.create();
        try {
            gfx.translate((getWidth() - WIDTH * s) / 2, (getHeight() - HEIGHT * s) / 2);
            gfx.scale(s, s);
            gfx.clipRect(0, 0, WIDTH, HEIGHT);
            new Console.Face(gfx, io).paint();
        } finally {
            gfx.dispose();
        }
    }
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            Desktop game = new Desktop();
            JFrame frame = new JFrame("EchoTick · 时序回响");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setContentPane(game);
            frame.pack();
            Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            frame.setSize(Math.min(frame.getWidth(), bounds.width), Math.min(frame.getHeight(), bounds.height));
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
            game.requestFocusInWindow();
        });
    }
}
