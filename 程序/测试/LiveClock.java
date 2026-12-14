
import com.cburch.logisim.circuit.Simulator;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.comp.ComponentDrawContext;
import com.cburch.logisim.file.Loader;
import com.cburch.logisim.file.LogisimFile;
import com.cburch.logisim.gui.main.Canvas;
import com.cburch.logisim.gui.main.Frame;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.proj.Project;
import com.cburch.logisim.tools.PokeTool;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;

/**
 * 课程版 Logisim 的连续时钟验收。使用 Swing 画布的手形工具和键盘监听器。
 * 不显示窗口、不抢桌面焦点、不写寄存器，也不手动推进仿真时钟。
 * 每一步只等 CPU 回应当前按键序号，不用固定延时推断通关。
 */
public final class LiveClock {
    // 未显示的 Swing 窗口没有 OS 光标。只为手形工具提供这一次鼠标点击的坐标。
    private static final class InputCanvas extends Canvas {
        java.awt.Point cursor=new java.awt.Point();
        InputCanvas(Project project){super(project);}
        @Override public java.awt.Point getMousePosition(){return new java.awt.Point(cursor);}
        @Override public double getZoomFactor(){return 1.0;}
    }
    private Project project;
    private InputCanvas canvas;
    private PokeTool hand;
    private InstanceState io;
    private Component display;
    private int serial;
    private File output;

    private void open(File file) throws Exception {
        LogisimFile circuit=new Loader(null).openLogisimFile(file.getAbsoluteFile());
        project=new Project(circuit);
        Frame frame=new Frame(project);
        if(project.getFrame()==null)project.setFrame(frame);
        frame.addNotify();
        frame.setSize(1460,960);
        frame.validate();
        canvas=new InputCanvas(project);
        canvas.setCanvasPane(new com.cburch.logisim.gui.generic.CanvasPane(canvas));
        canvas.setSize(1220,940);
        hand=new PokeTool();
        project.setTool(hand);
        for(Component c:circuit.getMainCircuit().getNonWires()){
            if("EchoPanel".equals(c.getFactory().getName())){
                display=c;
                io=project.getCircuitState().getInstanceState(c);
            }
        }
        if(io==null)throw new AssertionError("Missing EchoPanel");
        Simulator sim=project.getSimulator();
        sim.setTickFrequency(4096);
        sim.setIsRunning(true);
        sim.setIsTicking(true);
        System.out.println("Logisim continuous clock: "+sim.getTickFrequency()+" Hz, canvas zoom "+canvas.getZoomFactor());
    }
    private int[] read() throws Exception {
        Object data=io.getData();
        if(data==null)return new int[5];
        synchronized(data){
            return ((int[])data.getClass().getField("word").get(data)).clone();
        }
    }
    private int[] waitFor(int key) throws Exception {
        if(key!=0)serial++;
        long start=System.nanoTime();
        for(;;){
            int[] words=read();
            if(key==0?words[0]==16:words[4]==(serial<<8|key))return words;
            if(System.nanoTime()-start>12000000000L)
                throw new AssertionError("Timed out at input "+serial+" key "+key+" words "+Arrays.toString(words));
            Thread.sleep(4);
        }
    }
    private void begin() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            int x=display.getLocation().getX()+150, y=display.getLocation().getY()+375;
            Graphics2D g=new BufferedImage(1220,940,BufferedImage.TYPE_INT_RGB).createGraphics();
            canvas.cursor=new java.awt.Point(x,y);
            long now=System.currentTimeMillis();
            hand.mousePressed(canvas,g,new MouseEvent(canvas,MouseEvent.MOUSE_PRESSED,now,
                           MouseEvent.BUTTON1_DOWN_MASK,x,y,1,false,MouseEvent.BUTTON1));
            hand.mouseReleased(canvas,g,new MouseEvent(canvas,MouseEvent.MOUSE_RELEASED,now,
                           0,x,y,1,false,MouseEvent.BUTTON1));
            g.dispose();
        });
    }
    private int[] send(int k) throws Exception {
        SwingUtilities.invokeAndWait(()->{
            for(int type:new int[]{KeyEvent.KEY_PRESSED,KeyEvent.KEY_RELEASED}){
                KeyEvent e=new KeyEvent(canvas,type,System.currentTimeMillis(),0,RealCircuit.KEY[k],KeyEvent.CHAR_UNDEFINED);
                for(KeyListener listener:canvas.getKeyListeners()){
                    if(type==KeyEvent.KEY_PRESSED)listener.keyPressed(e);
                    else listener.keyReleased(e);
                }
            }
        });
        return waitFor(k);
    }
    private void capture(String name) throws Exception {
        if(output==null)return;
        BufferedImage image=new BufferedImage(1152,648,BufferedImage.TYPE_INT_RGB);
        SwingUtilities.invokeAndWait(()->{
            Graphics2D g=image.createGraphics();
            g.translate(-display.getLocation().getX(),-display.getLocation().getY());
            display.draw(new ComponentDrawContext(canvas,project.getCurrentCircuit(),project.getCircuitState(),g,g));
            g.dispose();
        });
        ImageIO.write(image,"png",new File(output,name+".png"));
    }
    private void run(File file) throws Exception {
        SwingUtilities.invokeAndWait(()->{
            try{open(file);}catch(Exception ex){throw new RuntimeException(ex);}
        });
        waitFor(0);
        capture("title");
        begin();
        int[] w=waitFor(10);
        int count=0;
        for(int n=1;n<=10;n++){
            RealCircuit.Route route=RealCircuit.ROUTES[n-1];
            for(int i=0;i<=route.all.length();i++){
                if(i!=0)w=send(RealCircuit.MOVES.indexOf(route.all.charAt(i-1)));
                boolean won=i==route.all.length();
                int expected=Integer.parseInt(route.frames[i],16);
                int actual=(w[1]&255)<<12 | ((w[1]>>>8)&255)<<4 | ((w[1]>>>16)&3);
                int score=(1<<(won?n:n-1))-1;
                if((w[0]&15)!=(won?4:3)||((w[0]>>>4)&15)!=n||((w[0]>>>12)&255)!=i||
                   ((w[3]>>>8)&1023)!=score||(w[3]&255)!=(won?i:0)||actual!=expected||(w[3]>>>18)!=0)
                    throw new AssertionError("Mismatch at level "+n+" step "+i+" words "+Arrays.toString(w));
                count++;
                capture("L"+RealCircuit.pad(n)+"-"+RealCircuit.pad(i));
            }
            System.out.println("Live L"+RealCircuit.pad(n)+" CLEAR moves="+route.all.length()+
                " best="+(w[3]&255)+" mask="+((w[3]>>>8)&1023));
            w=send(RealCircuit.OK);
        }
        if((w[0]&15)!=1||((w[3]>>>8)&1023)!=1023||count!=213)
            throw new AssertionError("Unexpected finish "+Arrays.toString(w));
        capture("all-clear");
        System.out.println("LIVE PASS: 10 levels, 203 direction keys, 213 frames, 10/10 on selection screen");
    }
    public static void main(String[] args){
        try {
            LiveClock test=new LiveClock();
            if(args.length>1&&!"-".equals(args[1])){
                test.output=new File(args[1]);
                if(!test.output.isDirectory()&&!test.output.mkdirs())throw new Exception("Cannot create "+test.output);
            }
            test.run(new File(args[0]));
            System.exit(0);
        }catch(Throwable err){err.printStackTrace();System.exit(1);}
    }
}
