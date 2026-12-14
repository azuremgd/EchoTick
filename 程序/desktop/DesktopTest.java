package echo;

import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.*;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/** Repeat the Logisim fixtures through Swing input handlers. Excluded from the player JAR. */
public final class DesktopTest {
    private final Desktop game = new Desktop();
    private static final int[] KEYS = {
        KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN
    };

    private void click(int x, int y) {
        for (int type : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED}) {
            game.dispatchEvent(new MouseEvent(game, type, System.currentTimeMillis(), 0,
                    x, y, 1, false, MouseEvent.BUTTON1));
        }
    }

    private void press(int key) {
        for (KeyListener listener : game.getKeyListeners()) {
            long now = System.currentTimeMillis();
            listener.keyPressed(new KeyEvent(game, KeyEvent.KEY_PRESSED, now, 0, key, KeyEvent.CHAR_UNDEFINED));
            listener.keyReleased(new KeyEvent(game, KeyEvent.KEY_RELEASED, now, 0, key, KeyEvent.CHAR_UNDEFINED));
        }
    }

    private void render(String name) {
        BufferedImage image = new BufferedImage(game.getWidth(), game.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        game.paint(g);
        g.dispose();
        String dir = System.getProperty("shots");
        if (dir != null) {
            try { ImageIO.write(image, "png", new File(dir, name + ".png")); }
            catch (Exception e) { throw new RuntimeException(e); }
        }
    }

    private void mode(int expected) {
        if ((game.display()[0] & 15) != expected) throw new AssertionError("Expected screen " + expected);
    }

    private void run(List<String> rows) {
        game.setSize(864, 540);
        mode(0);
        render("title");
        click(120, 395); // Scaled help button, including letterbox offset
        mode(2);
        render("rules");
        press(KeyEvent.VK_B);
        mode(0);
        click(120, 305);
        mode(3);
        press(KeyEvent.VK_D);
        if ((game.display()[0] >>> 12 & 255) != 1) throw new AssertionError("WASD");
        press(KeyEvent.VK_Z);
        if ((game.display()[0] >>> 12 & 255) != 0) throw new AssertionError("Undo");
        press(KeyEvent.VK_LEFT);
        mode(5);
        press(KeyEvent.VK_R);
        mode(3);
        game.setSize(1152, 648);
        int count = 0;
        for (int n = 1; n <= 10; n++) {
            String[] row = rows.get(n - 1).split(" ");
            String path = row[0];
            if (path.length() + 2 != row.length) throw new AssertionError("Invalid fixture");
            for (int i = 0; i <= path.length(); i++) {
                if (i > 0) press(KEYS["LRUD".indexOf(path.charAt(i - 1))]);
                boolean won = i == path.length();
                int[] w = game.display();
                int actual = (w[1] & 255) << 12 | (w[1] >>> 8 & 255) << 4 | (w[1] >>> 16 & 3);
                mode(won ? 4 : 3);
                if (actual != Integer.parseInt(row[i + 1], 16) || (w[0] >>> 4 & 15) != n ||
                    (w[0] >>> 12 & 255) != i || (w[3] >>> 18) != 0 || (w[3] & 255) != (won ? i : 0) ||
                    (w[3] >>> 8 & 1023) != (1 << (won ? n : n-1)) - 1)
                    throw new AssertionError("Mismatch in level " + n + ", step " + i);
                count++;
                if (i == 0 || won || i == 13) render(n + "-" + i);
            }
            System.out.println("Swing L" + n + " CLEAR " + path.length() + " moves");
            press(KeyEvent.VK_ENTER);
        }
        mode(1);
        render("complete");
        if (count != 213 || (game.display()[3] >>> 8 & 1023) != 1023) throw new AssertionError("Progress");
        press(KeyEvent.VK_ESCAPE);
        click(1070, 34);
        mode(0);
        if (game.display()[3] != 0) throw new AssertionError("Reset");
        System.out.println("PASS 10/10, 203 directions, 213 frames, menu, scaling, undo, retry and reset");
    }

    public static void main(String[] args) throws Exception {
        List<String> rows = Files.readAllLines(Paths.get(args[0]));
        SwingUtilities.invokeAndWait(() -> new DesktopTest().run(rows));
    }
}
