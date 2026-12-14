import com.cburch.logisim.circuit.*;
import com.cburch.logisim.file.*;
import com.cburch.logisim.proj.Project;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.comp.ComponentDrawContext;
import com.cburch.logisim.instance.InstancePoker;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.data.Location;
import javax.imageio.ImageIO;
import java.awt.Canvas;
import java.awt.image.BufferedImage;
import java.awt.Graphics2D;
import java.awt.event.*;
import java.io.File;
import java.util.Arrays;
import java.lang.reflect.Field;

/**
 * 无窗口回归。直接加载项目和两个相对路径 JAR，按半周期驱动 Logisim 仿真。
 * 仅模拟用户输入并读取面板的 ECALL 寄存器，禁止直接改写 CPU、RAM 或面板状态。
 * 运行参数为项目路径，可再给出截图目录与 smoke 或 full 模式。
 */
public final class RealCircuit {
    static final int HOME=0, SELECT=1, HELP=2, PLAY=3, CLEAR=4, LOST=5;
    static final int LEFT=1, RIGHT=2, UP=3, DOWN=4, SPACE=5, UNDO=6, RESET=7, BACK=8, OK=9;
    static final int[] KEY={0,KeyEvent.VK_LEFT,KeyEvent.VK_RIGHT,KeyEvent.VK_UP,KeyEvent.VK_DOWN,
        KeyEvent.VK_SPACE,KeyEvent.VK_Z,KeyEvent.VK_R,KeyEvent.VK_ESCAPE,KeyEvent.VK_ENTER};
    static final String MOVES=" LRUD";
    // 第二版确认的分镜逐帧核对。每个五位十六进制字为 [本体 yx][分身 yx/ff][踏板 B:A]。
    static final class Route {
        final String record,all;
        final String[] frames;
        Route(String first,String sync,String rest,String expected) {
            record=first;
            all=first+sync+rest;
            if (first.length()!=sync.length() || first.length()>10 || !all.matches("[LRUD]+"))
                throw new AssertionError("Bad route");
            frames=expected.split(" ");
            if (frames.length!=all.length()+1) throw new AssertionError("Bad fixture");
        }
    }
    static final Route[] ROUTES={
        new Route("RLRRRR", "LLURRR", "RR", // 01 迟到两拍
                "64ff0 65ff0 64ff0 65ff0 66ff0 67ff0 68641 67650 66640 36650 37660 38670 39681 3a681 3b681"),
        new Route("LULLLLLL", "RRRURRRR", "RRRL", // 02 空中错车
                "7aff0 79ff0 49ff0 48ff0 47ff0 46ff0 45ff0 44ff0 437a1 44790 45490 46480 16470 17460 18450 49440 4a431 4b431 4c431 7d431 7c431"),
        new Route("RURRRRR", "RRRRLLR", "RRRLLL", // 03 坠向孤岛
                "42ff0 43ff0 13ff0 14ff0 15ff0 16ff0 17ff0 18420 19430 1a130 1b140 4c150 4b160 4a171 4b782 4c782 4d782 7e782 7d782 7c782 7b782"),
        new Route("RRURRRRRR", "LULLLLLLL", "LLUR", // 04 逆向列车
                "74ff0 75ff0 76ff0 46ff0 47ff0 48ff0 49ff1 4aff0 4bff0 4c742 4b750 1b760 1a460 19470 18480 17491 164a0 154b0 444c2 434c2 424c2 124c2 134c2"),
        new Route("LURRRRRR", "DLLULLLL", "LLULL", // 05 错位时空
                "46ff0 45ff0 15ff0 16ff0 17ff0 48ff1 49ff1 4aff0 4b460 7b450 7a150 79160 49171 48181 47190 461a0 451b2 741b2 731b2 131b2 121b2 111b2"),
        new Route("LLLLLLRL", "LLLLRLLU", "LLL", // 06 二次点亮
                "1eff0 1dff0 1cff0 1bff0 1aff0 19ff0 18ff0 19ff0 181e0 171d0 161c0 451b0 444a1 45490 44783 43790 13782 12782 11782 10782"),
        new Route("LLULLLLL", "RRRLLLLU", "LL", // 07 回环车站
                "4bff0 4aff0 49ff0 19ff0 18ff2 75ff0 74ff0 73ff0 724b1 734a0 74490 17190 46182 45750 44740 43730 13721 12721 11721"),
        new Route("RLRRLLLLLL", "LLDLRURULL", "LLLL", // 08 断层接力
                "71ff0 72ff0 71ff0 72ff0 1dff0 1cff0 1bff0 1aff0 19ff0 18ff0 47710 46720 45710 75720 741d1 757c0 457b0 467a0 16790 15780 14772 13772 12772 11772 10772"),
        new Route("LLURRRRR", "RRRRRRLL", "DRRR", // 09 穿门双拍
                "45ff0 44ff0 43ff0 13ff0 14ff1 15ff0 16ff2 17ff0 78450 79440 7a430 7b130 7c141 7d150 1d162 1c170 1b780 4b780 4c780 4d780 4e780"),
        new Route("LURRRRRRR", "RDLLLRRRR", "RRULLLL", // 10 最后的回响
                "34ff0 33ff0 13ff0 14ff0 15ff0 16ff0 17ff0 18ff0 39ff0 3a340 3b330 5b130 5a140 59150 58861 59870 5a880 5b892 5c8a0 5d8a0 5e8a0 1e8a0 1d8a0 1c8a0 1b8a0 1a8a0"),
    };
    final File output;
    int tests,serial,frames,moves;
    int maxLatency;
    final CircuitState state;
    final Propagator sim;
    final Component panel;
    final InstanceState io;
    final InstancePoker keys;
    final Canvas canvas = new Canvas();
    final Field words;
    int cycles;
    RealCircuit(File file,File out) throws Exception {
        output=out;
        LogisimFile f = new Loader(null).openLogisimFile(file.getAbsoluteFile());
        Project p = new Project(f);
        p.getSimulator().shutDown();
        Circuit main = f.getMainCircuit();
        for (Circuit c:f.getCircuits()) {
            if (c.getWidthIncompatibilityData()!=null && !c.getWidthIncompatibilityData().isEmpty())
                throw new AssertionError("Wire width conflict in "+c.getName()+": "+c.getWidthIncompatibilityData());
        }
        state = new CircuitState(p, main);
        sim = state.getPropagator();
        propagate();
        Component display = null;
        for (Component c : main.getNonWires()) {
            if ("EchoPanel".equals(c.getFactory().getName())) display=c;
        }
        if (display == null) throw new AssertionError("Missing display");
        panel=display;
        io=state.getInstanceState(panel);
        Class<?> type=panel.getFactory().getClass();
        keys=(InstancePoker) type.getClassLoader().loadClass("echo.Console$Keys").newInstance();
        words=io.getData().getClass().getDeclaredField("word");
        words.setAccessible(true);
    }

    int[] read() {
        try { return (int[])words.get(io.getData()); }
        catch (IllegalAccessException e) {throw new AssertionError(e);}
    }
    int screen(){return read()[0]&15;}
    int level(){return (read()[0]>>>4)&15;}
    int step(){return (read()[0]>>>12)&255;}
    int hint(){return (read()[3]>>>18)&15;}
    int clearMask(){return (read()[3]>>>8)&1023;}
    int sequence(){return (read()[4]>>>8)&65535;}
    String status(){
        return "cycle="+cycles+" screen="+screen()+" level="+level()+" step="+step()+" words="+Arrays.toString(read());
    }
    void check(boolean ok,String why) {
        tests++;
        if (!ok) throw new AssertionError(why+" | "+status());
    }
    void equal(int got,int expected,String name) {
        check(got==expected,name+" expected="+expected+" actual="+got);
    }
    void propagate() {
        sim.propagate();
        if (sim.isOscillating()) throw new AssertionError("Oscillation after cycle " + cycles);
    }
    void tick(int count) {
        for (int i=0;i<count;i++) {
            sim.tick(); propagate();
            sim.tick(); propagate();
            cycles++;
        }
    }
    void mouse(int x,int y,boolean down) {
        Location loc=panel.getLocation();
        MouseEvent e=new MouseEvent(canvas, down?MouseEvent.MOUSE_PRESSED:MouseEvent.MOUSE_RELEASED,
            System.currentTimeMillis(),0,loc.getX()+x,loc.getY()+y,1,false,MouseEvent.BUTTON1);
        if (down) {
             if (!keys.init(io,e)) throw new AssertionError("Mouse press not accepted");
             keys.mousePressed(io,e);
        } else keys.mouseReleased(io,e);
        propagate();
    }
    void key(int code,boolean down) {
        KeyEvent e=new KeyEvent(canvas, down?KeyEvent.KEY_PRESSED:KeyEvent.KEY_RELEASED, System.currentTimeMillis(),0,code,KeyEvent.CHAR_UNDEFINED);
        if (down) keys.keyPressed(io,e);
        else keys.keyReleased(io,e);
        propagate();
    }
    void shot(String name) throws Exception {
        if (output==null) return;
        File file=new File(output,name+".png");
        BufferedImage img=new BufferedImage(1152,648,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=img.createGraphics();
        Location loc=panel.getLocation();
        g.translate(-loc.getX(),-loc.getY());
        panel.draw(new ComponentDrawContext(canvas,state.getCircuit(),state,g,g));
        g.dispose();
        ImageIO.write(img,"png",file);
    }

    void projectShot() throws Exception {
        if (output==null) return;
        BufferedImage img=new BufferedImage(1200,920,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=img.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0,0,1200,920);
        g.setColor(java.awt.Color.BLACK);
        state.getCircuit().draw(new ComponentDrawContext(canvas,state.getCircuit(),state,g,g),
                java.util.Collections.emptySet());
        g.dispose();
        ImageIO.write(img,"png",new File(output,"project.png"));
    }

    // 等待真实 CPU 发出按键确认。超时只用于故障定位，不用固定延时推断画面。
    void ack(int k) {
        int start=cycles;
        int expected=serial==65535?1:serial+1;
        while (sequence()==serial && cycles-start<4096) tick(1);
        equal(sequence(),expected,"acknowledgement serial, key "+k);
        equal(read()[4]&255,k,"acknowledged key");
        serial=expected;
        maxLatency=Math.max(maxLatency,cycles-start);
    }
    void tap(int k) {
        int vk=k>=20?KeyEvent.VK_0+(k-19)%10:KEY[k];
        // 按下后马上松开，中间没有时钟边沿。
        key(vk,true); key(vk,false);
    }
    void press(int k) { tap(k); ack(k); }
    void click(int x,int y,int k) {
        mouse(x,y,true); mouse(x,y,false);
        ack(k);
    }
    int recording() {
        // 最长 10 个三位键码。末键的高两位从位置字取回。
        return (read()[2]&0x0fffffff) | ((read()[1]>>>18&3)<<28);
    }
    void frame(int n,int s) {
        Route r=ROUTES[n-1];
        String expected=r.frames[s];
        int f=Integer.parseInt(expected,16);
        int w0=read()[0],w1=read()[1];
        equal(level(),n,"level");
        equal(step(),s,"step");
        equal(screen(),s==r.all.length()?CLEAR:PLAY,"screen");
        equal((w0>>>20)&15,r.record.length(),"recording capacity");
        equal(w1&255,f>>>12,"player");
        equal((w1>>>8)&255,(f>>>4)&255,"echo");
        equal((w1>>>16)&3,f&3,"plates");
        int record=0;
        for (int i=0;i<Math.min(s,r.record.length());i++)
            record|=MOVES.indexOf(r.record.charAt(i))<<(3*i);
        equal(recording(),record,"recorded commands");
    }
    void start() throws Exception {
        while (cycles<4096 && read()[0]!=16) tick(1);
        equal(read()[0],16,"initial screen");
        equal(sequence(),0,"initial acknowledgement");
        System.out.println("Boot "+status());
        shot("01-title");
        click(150,495,12); equal(screen(),HELP,"open help");
        shot("02-rules");
        click(1050,55,BACK); equal(screen(),HOME,"back from help");
        click(150,435,11); equal(screen(),SELECT,"open level selection");
        shot("03-select");
    }
    void select(int n) {
        equal(screen(),SELECT,"expected selection screen");
        press(19+n);
        frame(n,0);
    }
    static String pad(int i) {return i<10?"0"+i:String.valueOf(i);}
    void walk(String route) {
        for(int i=0;i<route.length();i++) press(MOVES.indexOf(route.charAt(i)));
    }
    // 每关首次通关只输入分镜中的方向键。测试分支在这之前独立重置。
    void run(int n) throws Exception {
        Route r=ROUTES[n-1];
        int start=cycles, before=clearMask();
        check((before & (1<<(n-1)))==0,"first visit before win");
        for(int s=0;s<=r.all.length();s++) {
            if(s>0) {
                press(MOVES.indexOf(r.all.charAt(s-1)));
                moves++;
            }
            frame(n,s);
            frames++;
            equal(hint(),0,"no error on approved route");
            boolean won=s==r.all.length();
            equal(read()[3]&255,won?s:0,"best step count");
            equal(clearMask(),won?before|(1<<(n-1)):before,"cleared mask");
            String id="L"+pad(n);
            if(n==5 || (s==0 && n!=5) || (n==10 && (s==14 || s==17)) ||
                    (n==8 && s==15) || (n==9 && s==14) || (n==3 && s==14)) shot(id+"-step"+pad(s));
            if(n==5 && s==13) projectShot();
            if(won) shot(id+"-clear");
        }
        System.out.println("Level "+pad(n)+" OK  "+r.all.substring(0,r.record.length())+
                " / "+r.all.substring(r.record.length(),2*r.record.length())+
                " / "+r.all.substring(2*r.record.length())+"  "+r.all.length()+" moves, "+
                r.frames.length+" frames, "+(cycles-start)+" CPU cycles, mask="+clearMask());
    }
    void edges() throws Exception {
        frame(1,0);
        press(UP);frame(1,0);equal(hint(),1,"climb hint");
        press(SPACE);frame(1,0);equal(hint(),10,"space cannot wait");
        press(UNDO);frame(1,0);equal(hint(),4,"empty history hint");
        key(KEY[RIGHT],true);
        ack(RIGHT);
        for(int i=0;i<3;i++){key(KEY[RIGHT],true);tick(48);}
        key(KEY[RIGHT],false);tick(96);
        equal(sequence(),serial,"long press repeated");
        frame(1,1);
        press(RESET);frame(1,0);
        // 出错后第一次 Z 只清除失败画面，保留最后一个安全帧。
        walk("RLRLRL");
        equal(screen(),LOST,"overlap at spawn");equal(hint(),5,"spawn hint");
        shot("fail-spawn");
        press(UNDO);equal(screen(),PLAY,"undo loss");equal(step(),5,"undo loss position");
        equal(read()[1]&65535,0xff65,"pre-failure position");
        press(RESET);walk("RLRRULL");
        equal(screen(),LOST,"head-on exchange");equal(hint(),6,"swap hint");
        press(OK);frame(1,0);walk("RLRLRRL");
        equal(screen(),LOST,"same destination");equal(hint(),5,"overlap hint");
        press(RESET);frame(1,0);press(LEFT);
        equal(screen(),LOST,"abyss");equal(hint(),7,"abyss hint");
        press(OK);frame(1,0);
        // 同一时钟边沿前的 6 个按键应全部保留。多余输入不能挤掉已入队的事件。
        int[] burst={RIGHT,LEFT,RIGHT,RESET,RIGHT,LEFT};
        for(int k:burst)tap(k);
        tap(UP);
        for(int k:burst)ack(k);
        frame(1,2);
        press(RESET);frame(1,0);
        System.out.println("Boundary OK: invalid climb, no wait, empty undo, held key, spawn, swap, collision, fall, retry, FIFO");
    }
    void rewind() throws Exception {
        select(5);
        String route=ROUTES[4].all;
        walk(route.substring(0,19));frame(5,19);
        // 分身驻留、两块同色踏板接力、生成分身、重写录制区。
        for(int i=18;i>=0;i--){press(UNDO);frame(5,i);}
        walk("RL");
        equal(recording(),RIGHT|(LEFT<<3),"record replacement after undo");
        press(RESET);frame(5,0);
        // 第 13 步错误下梯导致撤桥。分身掉到 A 踏板后，桥会接通，但分身不能回升。
        walk(route.substring(0,12));frame(5,12);
        press(DOWN);equal(step(),13,"bridge removed");
        equal(read()[1]&0x3ffff,0x14879,"ghost dropped to A");
        shot("L05-drop");
        walk("LLL");equal(step(),16,"replay count after wrong turn");
        equal(read()[1]&0x3ffff,0x4b76,"missed B");
        equal(hint(),9,"missed switch warning");shot("L05-warning");
        for(int i=0;i<4;i++)press(UNDO);
        frame(5,12);press(LEFT);frame(5,13);press(UNDO);frame(5,12);
        // 无效的分身动作仍消耗一次回放，下一步继续执行余下的指令。
        press(RESET);walk("LURRRLDLRRRULL");
        equal(read()[1]>>>8&255,0x17,"echo before unavailable ladder");
        press(LEFT);equal(step(),15,"echo blocked but action consumed");
        equal(read()[1]>>>8&255,0x17,"echo stayed on upper floor");
        press(LEFT);equal(read()[1]>>>8&255,0x16,"echo continued after invalid action");
        System.out.println("Level 05 replay OK: 19 undo steps, bridge loss, warning, recovery, blocked echo");
    }
    void longRecord() {
        select(8);
        // 这里专门把第十条录成下梯（100），使三十位录制字的最高位为 1。
        walk("RLRRLRRRUD");equal(step(),10,"ten recorded keys");
        equal(recording()>>>27,DOWN,"high bit of tenth command");
        press(UNDO);equal(recording()>>>27,0,"high bits cleared by undo");
        press(DOWN);equal(recording()>>>27,DOWN,"rewrite tenth command");
        walk("LLLLLLLLL");equal(read()[1]>>>8&255,0x45,"echo before tenth replay");
        press(LEFT);equal(step(),20,"tenth replay done");
        equal(read()[1]>>>8&255,0x75,"echo descended full ladder");
        System.out.println("Level 08 recording OK: 30 bits, undo, rewrite and replay of tenth command");
    }
    void mapNavigation() {
        press(BACK);equal(screen(),SELECT,"return to selection");
        equal((read()[0]>>>8)&15,4,"selected card");
        press(DOWN);equal((read()[0]>>>8)&15,9,"change row");
        press(OK);frame(10,0);
        walk(ROUTES[9].all.substring(0,10));frame(10,10);
        press(RIGHT);equal(hint(),2,"wall hint");frame(10,10);
        press(DOWN);frame(10,11);
        press(RIGHT);equal(hint(),3,"locked gate hint");frame(10,11);
        press(SPACE);frame(10,11);equal(hint(),10,"cannot wait during playback");
        press(BACK);equal(screen(),SELECT,"return from level 10");
        longRecord();
        press(BACK);press(UP);equal((read()[0]>>>8)&15,2,"up to previous row");
        press(LEFT);press(LEFT);press(OK);frame(1,0);
        System.out.println("Navigation OK: title, help, selection, numeric keys, wall and locked gate freeze both actors");
    }
    void test(boolean full) throws Exception {
        start();
        if(!full) {
            click(1000,170,24);frame(5,0);run(5);
            equal(frames,22,"level 5 frames");
        } else {
            click(1050,55,BACK);equal(screen(),HOME,"back from level selection");
            click(150,375,10);frame(1,0);
            edges();
            press(BACK);equal(screen(),SELECT,"return to selection");
            rewind();
            mapNavigation();
            // 新增两个非常规分支。分身停在路中，或停在尚未撤掉的翻板上。
            press(BACK);select(2);walk("LULLLLLLRRRULLLL");
            equal(step(),16,"echo obstructs corridor");equal(hint(),9,"blocked by echo");
            press(BACK);select(3);walk("RURRRRRRRRRRRL");
            equal(step(),14,"echo on trap");equal(hint(),9,"unreachable from lower platform");
            press(BACK);select(1);
            System.out.println("Reachability OK: stationary echo blocks a corridor or stays on trap");
            for(int n=1;n<=10;n++){
                run(n);
                press(OK);
            }
            equal(screen(),SELECT,"all stages completed");
            equal(clearMask(),1023,"all stages marked complete");
            equal(moves,203,"approved route moves");
            equal(frames,213,"route frames including 10 starting positions");
            shot("all-clear");
            for(int i=1;i<=10;i++) {
                select(i);
                equal(read()[3]&255,ROUTES[i-1].all.length(),"saved best after revisit");
                press(BACK);
            }
            press(BACK);equal(screen(),HOME,"home before hardware reset");
            mouse(1060,30,true);tick(8);mouse(1060,30,false);tick(128);
            equal(read()[0],16,"hardware reset");
            equal(sequence(),0,"hardware reset serial");
            equal(clearMask(),0,"hardware reset mask");
            int before=serial;serial=0;
            press(OK);frame(1,0);equal(read()[3]&255,0,"hardware reset score");
            serial+=before;
            System.out.println("Scores OK: 10 saved records, mask 1023, hardware reset clears progress");
        }
        System.out.println("PASS moves="+moves+" frames="+frames+" checks="+tests+" acknowledged="+serial+" cycles="+cycles+" slowest="+maxLatency);
    }
    public static void main(String[] args) {
        RealCircuit h=null;
        try {
            if (args.length<1||args.length>3) throw new IllegalArgumentException("RealCircuit <project.circ> [screenshotDir|-] [smoke|full]");
            File out=(args.length>=2&&!"-".equals(args[1]))?new File(args[1]):null;
            if(out!=null && !out.isDirectory() && !out.mkdirs())throw new IllegalArgumentException("Cannot create "+out);
            String mode=args.length<3?"full":args[2];
            if(!"smoke".equals(mode)&&!"full".equals(mode))throw new IllegalArgumentException("Unknown mode "+mode);
            h=new RealCircuit(new File(args[0]),out);
            h.test("full".equals(mode));
            System.exit(0);
        } catch(Throwable ex) {
            if(h!=null) {
                System.err.println(h.status());
                try {h.shot("unexpected");} catch (Throwable ignored) { }
            }
            ex.printStackTrace();
            System.exit(1);
        }
    }
}
