package echo;

import com.cburch.logisim.data.*;
import com.cburch.logisim.instance.*;
import com.cburch.logisim.tools.AddTool;
import com.cburch.logisim.tools.Library;
import com.cburch.logisim.tools.Tool;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;

/** Logisim 2.15 外设：事件 FIFO + 显示寄存器。游戏决策全部在时序回响.asm。 */
public final class Console extends Library {
    private final List<Tool> tools=Collections.<Tool>singletonList(new AddTool(new Panel()));
    public List<Tool> getTools(){return tools;}
    public String getName(){return "Echo Circuit I/O";}

    private static final int[] CARD_X={42,258,475,691,908};
    private static final int[] BTN_X={20,78,156,214,296,432,542,656};
    private static final int[] BTN_W={52,52,52,52,122,96,96,96};

    public static final class State implements InstanceData {
        public int[] word=new int[5];
        private int[] pending=new int[4];
        private ArrayDeque<Integer> fifo=new ArrayDeque<Integer>();
        private HashSet<Integer> down=new HashSet<Integer>();
        int serial,held;
        boolean reset,full,faceLeft,echoLeft;
        public synchronized State clone(){
            State d=new State();
            d.word=word.clone();d.pending=pending.clone();
            d.serial=serial;d.held=held;d.reset=reset;d.full=full;
            d.faceLeft=faceLeft;d.echoLeft=echoLeft;
            d.fifo.addAll(fifo);d.down.addAll(down);
            return d;
        }
        void push(int key){
            if(key==0||reset)return;
            if(fifo.size()>=6){full=true;return;}
            full=false;
            serial=serial==65535?1:serial+1;
            fifo.addLast((serial<<8)|key);
        }
        void output(int bus){
            int ch=bus>>>28, payload=bus&0xfffffff;
            if(ch==4){
                if(!fifo.isEmpty() && fifo.peekFirst()==payload){
                    fifo.removeFirst();full=false;
                }
                word[4]=payload;
            } else if(ch<4){
                pending[ch]=payload;
                if(ch==0){
                    // 仅在完整帧提交时更新视觉朝向，坐标取自 CPU。
                    int l=(payload>>>4)&15;
                    boolean left=l==2||l==5||l==6||l==7||l==9||l==10;
                    if((payload>>>12&255)==0){faceLeft=left;echoLeft=left;}
                    int x=pending[1]&255,oldX=word[1]&255;
                    int g=pending[1]>>>8&255,oldG=word[1]>>>8&255;
                    if((payload>>>12&255)>0&&Math.abs((x&15)-(oldX&15))==1)faceLeft=(x&15)<(oldX&15);
                    if(oldG==255)echoLeft=left;
                    else if(Math.abs((g&15)-(oldG&15))==1)echoLeft=(g&15)<(oldG&15);
                    System.arraycopy(pending,0,word,0,4);
                }
            }
        }
    }
    static State state(InstanceState s){
        State d=(State)s.getData();
        if(d==null){d=new State();s.setData(d);}
        return d;
    }
    public static final class Keys extends InstancePoker {
        public boolean init(InstanceState s,MouseEvent e){return true;}
        private static int hit(int mode,int x,int y){
            if(x<0||x>=1152||y<0||y>=648)return 0;
            if(mode==0){
                for(int i=0;i<3;i++)if(x>=80&&x<311&&y>=345+60*i&&y<405+60*i)return 10+i;
                return 0;
            }
            if(y<83&&x>=974)return 8;
            if(mode==2)return y>=515&&y<=585&&x>=966?10:0;
            if(mode==1){
                for(int i=0;i<10;i++){
                    int dx=x-CARD_X[i%5],dy=y-104-218*(i/5);
                    if(dx>=0&&dx<203&&dy>=0&&dy<196)return 20+i;
                }
                return 0;
            }
            if(mode>=4&&y>=363&&y<=424&&x>=226&&x<=638)
                return x<=420?(mode==4?9:6):7;
            if(y>=608)for(int i=0;i<8;i++)if(i!=4&&x>=BTN_X[i]&&x<BTN_X[i]+BTN_W[i])return i+1;
            return 0;
        }
        public void mousePressed(InstanceState s,MouseEvent e){
            Location p=s.getInstance().getLocation();
            int x=e.getX()-p.getX(),y=e.getY()-p.getY();
            State d=state(s);
            synchronized(d){
                if(d.held!=0)return;
                if((d.word[0]&15)==0&&x>=1000&&y<54){
                    d.reset=true; d.fifo.clear();d.down.clear(); d.held=-1;
                    d.serial=0; d.full=false;Arrays.fill(d.word,0);Arrays.fill(d.pending,0);
                }else{
                    d.held=hit(d.word[0]&15,x,y);d.push(d.held);
                }
            }
            s.fireInvalidated();
        }
        public void mouseReleased(InstanceState s,MouseEvent e){
            State d=state(s);
            synchronized(d){d.held=0;d.reset=false;}
            s.fireInvalidated();
        }
        public void stopEditing(InstanceState s){
            State d=state(s);
            synchronized(d){d.down.clear();d.reset=false;d.held=0;}
            s.fireInvalidated();
        }
        static int key(int k){
            if(k>=KeyEvent.VK_NUMPAD0&&k<=KeyEvent.VK_NUMPAD9)k+=KeyEvent.VK_0-KeyEvent.VK_NUMPAD0;
            if(k>=KeyEvent.VK_0&&k<=KeyEvent.VK_9)return 20+(k-KeyEvent.VK_0+9)%10;
            switch(k){
                case KeyEvent.VK_LEFT: case KeyEvent.VK_A:return 1;
                case KeyEvent.VK_RIGHT:case KeyEvent.VK_D:return 2;
                case KeyEvent.VK_UP:case KeyEvent.VK_W:return 3;
                case KeyEvent.VK_DOWN:case KeyEvent.VK_S:return 4;
                case KeyEvent.VK_SPACE:return 5;
                case KeyEvent.VK_Z:return 6;
                case KeyEvent.VK_R:return 7;
                case KeyEvent.VK_ESCAPE:case KeyEvent.VK_BACK_SPACE:case KeyEvent.VK_B:return 8;
                case KeyEvent.VK_ENTER:return 9;
                default:return 0;
            }
        }
        public void keyPressed(InstanceState s,KeyEvent e){
            if(e.isAltDown()||e.isControlDown()||e.isMetaDown())return;
            int k=key(e.getKeyCode());if(k==0)return;
            State d=state(s);
            synchronized(d){if(d.down.add(k))d.push(k);}
            s.fireInvalidated();e.consume();
        }
        public void keyReleased(InstanceState s,KeyEvent e){
            int k=key(e.getKeyCode());if(k==0)return;
            State d=state(s);synchronized(d){d.down.remove(k);}
            s.fireInvalidated();e.consume();
        }
    }

    public static final class Panel extends InstanceFactory {
        public Panel(){
            super("EchoPanel");
            setOffsetBounds(Bounds.create(0,0,1152,650));
            Port[] ports={new Port(200,650,Port.OUTPUT,32),
                          new Port(580,650,Port.INPUT,32),new Port(960,650,Port.OUTPUT,1)};
            ports[0].setToolTip(()->"KEYS · 键盘缓冲");
            ports[1].setToolTip(()->"DISPLAY · ECALL 34");
            ports[2].setToolTip(()->"RST · 复位");
            setPorts(ports);setInstancePoker(Keys.class);
        }
        public void propagate(InstanceState s){
            State d=state(s);
            Value bus=s.getPort(1);int front;boolean rst;
            synchronized(d){
                if(!d.reset&&bus.isFullyDefined())d.output(bus.toIntValue());
                front=d.fifo.isEmpty()?0:d.fifo.peekFirst();rst=d.reset;
            }
            s.setPort(0,Value.createKnown(BitWidth.create(32),front),1);
            s.setPort(2,rst?Value.TRUE:Value.FALSE,1);
        }
        public void paintInstance(InstancePainter p){
            Graphics2D g=(Graphics2D)p.getGraphics().create();
            g.translate(p.getLocation().getX(),p.getLocation().getY());
            State d=(State)p.getData();
            new Face(g,d==null?new State():d.clone()).paint();
            g.dispose();p.drawPorts();
        }
        public void paintGhost(InstancePainter p){p.drawBounds();}
    }

    private static final class Art {
        static final Map<String,BufferedImage> cache=new HashMap<String,BufferedImage>();
        static final String[] name=new String[11], grid=new String[11];
        static InputStream open(String path) throws IOException {
            InputStream in=Console.class.getResourceAsStream("/art/"+path);
            if(in==null)throw new FileNotFoundException("art/"+path);
            return in;
        }
        static synchronized BufferedImage get(String id){
            BufferedImage img=cache.get(id);
            if(img==null)try(InputStream in=open(id+".png")){
                img=ImageIO.read(in);
                if(img==null)throw new IOException("Invalid PNG "+id);
                cache.put(id,img);
            }catch(IOException e){throw new IllegalStateException(e);}
            return img;
        }
        static synchronized void load(){
            if(grid[10]!=null)return;
            try(BufferedReader r=new BufferedReader(new InputStreamReader(open("board.txt"),"UTF-8"))){
                for(int i=1;i<=10;i++){
                    String[] row=r.readLine().split("\\|");
                    name[i]=row[0];grid[i]=row[2];
                }
            }catch(IOException e){throw new IllegalStateException(e);}
        }
    }

    /** 显示层只读 CPU 的五个显示字。记录格高亮表示分身下一条指令。 */
    static final class Face {
        static final int WHITE=0xfff5df,FADE=0xabbcd1,MINT=0x72f4dc,GOLD=0xffcb7e,
            INK=0x101b31,LINE=0x34445f,PINK=0xff97c3,BLUE=0x77cdff;
        static final String[] ZONE={"暮色天文台","潮汐实验室","永夜钟室"};
        static final String[][] GOAL={
            {"",""},
            {"让分身停在蓝色踏板上。","先绕两步，给爬梯留时间。"},
            {"迎面撞上分身前，","找一条高处的路错开它。"},
            {"岛上没有梯子。试试撤掉","分身脚下的蓝色翻板。"},
            {"分身只会短暂经过蓝踏板。","在门前抓住这一拍。"},
            {"分身过桥时别让桥断了。","两块蓝踏板可以接力。"},
            {"一次折返能把灯点亮两次。","让分身最后停在粉踏板。"},
            {"紫色通道能往返穿行。","从另一端出来就要赶去闸门。"},
            {"赶在分身走上翻板前撤板，","让它去下层点亮粉色光桥。"},
            {"两道门各开一拍。","借传送通道赶到第二道门。"},
            {"让分身落入紫色通道，","赶在它离开粉踏板前进门。"}
        };
        static final String[] MOVES={"","向左","向右","上梯","下梯"};
        static final String[] HINT={"","这里没有可用的梯子","前方有墙或已到边界","闸门关闭，先踩对应踏板",
            "还没有可撤销的动作","两人落在了同一格","迎面相撞，不能交换位置","掉入了深渊","步数已满，请撤销或重试",
            "出口已不可达，按 Z 撤销或 R 重试","空格不能等待，请用方向键移动"};
        final Graphics2D g;final State d;
        final int mode,level,cursor,step,n,p,echo,pressed,log,mask,best,hint;
        Face(Graphics2D g,State d){
            this.g=g;this.d=d;
            int h=d.word[0],v=d.word[1],status=d.word[3];
            mode=h&15;level=Math.max(1,Math.min(10,h>>>4&15));cursor=h>>>8&15;
            step=h>>>12&255;n=Math.max(1,Math.min(10,h>>>20&15));
            p=v&255;echo=v>>>8&255;pressed=v>>>16&3;
            // 10 条指令共 30 位。通道 2 装低 28 位，通道 1 的 18、19 位补齐第十条。
            log=d.word[2]|((v>>>18&3)<<28);
            mask=status>>>8&1023;
            best=status&255;hint=status>>>18&15;
        }
        void col(int c){g.setColor(new Color(c));}
        void box(int x,int y,int w,int h,int c){col(c);g.fillRect(x,y,w,h);}
        void border(int x,int y,int w,int h,int c,int thickness){
            box(x,y,w,thickness,c);box(x,y+h-thickness,w,thickness,c);
            box(x,y,thickness,h,c);box(x+w-thickness,y,thickness,h,c);
        }
        static String pad(int v){return (v<10?"0":"")+v;}
        void text(String s,int x,int y,int sz,int c,boolean bold,boolean center){
            boolean ascii=true;
            for(int i=0;i<s.length();i++)if(s.charAt(i)>127){ascii=false;break;}
            Font f=new Font(ascii?"Consolas":"Microsoft YaHei",bold?Font.BOLD:Font.PLAIN,sz);
            if(!ascii&&!f.canDisplay('时'))f=new Font("Dialog",bold?Font.BOLD:Font.PLAIN,sz);
            g.setFont(f);col(c);
            g.drawString(s,x-(center?g.getFontMetrics().stringWidth(s)/2:0),y);
        }
        void label(String s,int x,int y,int sz,int c){text(s,x,y,sz,c,false,false);}
        void bold(String s,int x,int y,int sz,int c){text(s,x,y,sz,c,true,false);}
        void mid(String s,int x,int y,int sz,int c){text(s,x,y,sz,c,true,true);}
        void arrow(int key,int x,int y,int c){
            col(c);
            if(key==0||key>4){box(x-1,y-1,3,3,c);return;}
            Graphics2D a=(Graphics2D)g.create();
            a.translate(x,y);
            int turn=key==1?2:key==2?0:key==3?-1:1;
            a.rotate(turn*Math.PI/2);
            a.setStroke(new BasicStroke(2f,BasicStroke.CAP_SQUARE,BasicStroke.JOIN_MITER));
            a.drawLine(-8,0,7,0);a.drawLine(1,-6,7,0);a.drawLine(1,6,7,0);a.dispose();
        }
        void gridIcon(int x,int y,int c){
            for(int i=0;i<4;i++)border(x+9*(i%2),y+9*(i/2),7,7,c,2);
        }
        void paint(){
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            box(0,0,1152,650,INK);
            Art.load();
            if(mode==0)title();
            else if(mode<=2)menu();
            else game();
            if(d.full){box(433,11,265,40,INK);mid("按键队列已满，请稍等",565,37,16,GOLD);}
            else if(!d.fifo.isEmpty()){
                int count=d.fifo.size();
                box(540,15,92,32,INK);mid("输入  "+count,586,37,15,MINT);
            }
        }
        void title(){
            g.drawImage(Art.get("title"),0,0,null);
            String[] names={"开始旅程","选择关卡","玩法与操作"};
            for(int i=0;i<3;i++){
                int y=350+i*60;boolean lit=cursor==i||d.held==i+10;
                if(lit){
                    col(GOLD);g.fillPolygon(new int[]{84,303,303,290,84},new int[]{y,y,y+37,y+50,y+50},5);
                }
                int c=lit?INK:MINT;
                if(i==0){col(c);g.fillPolygon(new int[]{103,103,117},new int[]{y+16,y+34,y+25},3);}
                else if(i==1)gridIcon(101,y+17,c);
                else{border(101,y+18,10,14,c,2);border(109,y+18,10,14,c,2);box(109,y+20,2,14,c);}
                bold(names[i],137,y+33,21,lit?INK:0xe4ecfc);
            }
            g.setColor(new Color(8,16,32,180));g.fillRect(1018,14,116,32);
            mid("硬件复位",1076,36,14,0xe1e9f4);
            if(d.word[0]==0){
                box(83,540,427,33,INK);
                bold("时钟滴答频率  4.1 KHz    ·    Ctrl + K 开始",96,562,15,GOLD);
            }else if(mask!=0)bold("已通关   "+Integer.bitCount(mask)+" / 10",85,558,16,MINT);
        }
        void menu(){
            g.drawImage(Art.get(mode==1?"select":"rules"),0,0,null);
            arrow(1,1031,57,FADE);bold("返回标题",1047,63,15,0xc7d6e9);
            if(mode==2){
                bold("查看第一关",999,557,16,MINT);arrow(2,1101,551,MINT);return;
            }
            for(int i=0;i<10;i++){
                int x=CARD_X[i%5],y=104+218*(i/5);
                if((mask&(1<<i))!=0){
                    box(x+132,y+7,64,24,0x103039);mid("已通关",x+164,y+24,13,MINT);
                }
                if(cursor==i)border(x-4,y-4,211,203,GOLD,3);
            }
            bold("已通关   "+Integer.bitCount(mask)+" / 10",826,63,16,MINT);
        }
        void place(String name,int pos,int dy){
            g.drawImage(Art.get(name),54*(pos%16)-27,68+54*(pos/16)-27+dy,null);
        }
        void drawMap(){
            Shape clip=g.getClip();
            g.clipRect(0,68,864,540);
            g.drawImage(Art.get("map"+level),0,68,null);
            String grid=Art.grid[level];
            int a=pressed&1,b=pressed>>>1;
            for(int i=0;i<160;i++){
                switch(grid.charAt(i)){
                    case '=':place("bridgeA"+a,i,0);break;
                    case '+':place("bridgeB"+b,i,0);break;
                    case 'v':place("trapA"+a,i,0);break;
                    case 'a':place("padA"+((p==i||echo==i)?1:0),i,0);break;
                    case 'b':place("padB"+((p==i||echo==i)?1:0),i,0);break;
                    case 'A':place("doorA"+((p==i||echo==i)?1:a),i,0);break;
                    case 'B':place("doorB"+((p==i||echo==i)?1:b),i,0);break;
                    case 'S':
                        if(p!=i&&echo!=i){
                            int x=54*(i%16)+17,y=68+54*(i/16)+28;
                            box(x,y,3,26,FADE);box(x+3,y,14,10,FADE);
                        }
                        break;
                }
            }
            if(echo<160)place(d.echoLeft?"gL":"g",echo,"ab".indexOf(grid.charAt(echo))>=0?-5:0);
            if(p<160)place(d.faceLeft?"pL":"p",p,"ab".indexOf(grid.charAt(p))>=0?-5:0);
            g.setClip(clip);
        }
        void game(){
            box(0,0,1152,68,0x0d1629);box(0,66,1152,2,LINE);
            bold(pad(level),28,45,34,GOLD);bold(Art.name[level],82,45,25,WHITE);
            int sep=level==10?250:211;
            box(sep,23,2,24,LINE);
            label(ZONE[level<=3?0:level<=7?1:2],sep+19,41,16,FADE);
            if(!d.full&&d.fifo.isEmpty()){
                arrow(3,451,35,GOLD);arrow(4,474,35,GOLD);
                label("走完整架梯子算一步",494,41,15,0xd4deec);
            }
            if(best>0){label("最佳",730,41,15,FADE);bold(pad(best),773,41,21,MINT);}
            label("已走步数",852,41,15,FADE);bold(pad(step),926,43,24,WHITE);
            gridIcon(1029,26,FADE);bold("关卡选择",1057,41,16,0xd4deec);
            drawMap();
            sidebar();footer();
            if(mode==4||mode==5)result();
        }
        void sidebar(){
            g.setPaint(new GradientPaint(864,68,new Color(0x14243b),1030,540,new Color(0x0e172a)));
            g.fillRect(864,68,288,540);box(864,68,2,540,LINE);
            boolean rec=step<n,frozen=step>=n*2;
            int active=rec?step:Math.min(n,step-n),color=rec?GOLD:frozen?0xcabbff:MINT;
            if(rec){border(891,96,16,16,color,2);box(896,101,6,6,color);}
            else if(!frozen){
                col(color);
                for(int j=0;j<2;j++){int x=890+8*j;g.fillPolygon(new int[]{x+7,x,x},new int[]{104,96,112},3);}
            }else{box(892,98,12,12,color);}
            bold(rec?"录制本体":frozen?"分身停留":"分身回放",917,112,20,color);
            mid(active+" / "+n,1090,111,19,color);
            int stride=Math.min(35,244/n),width=stride-3;
            for(int i=0;i<n;i++){
                int x=889+stride*i;
                boolean past=!rec&&i<active,now=i==active;
                box(x,128,width,33,now&&!rec?MINT:past?0x142a36:0x09111f);
                border(x,128,width,33,now?color:rec&&i<step?0x906a42:LINE,1);
                arrow(log>>>(i*3)&7,x+width/2,144,rec?(i<step?GOLD:FADE):now?INK:past?0x8bb6b3:WHITE);
            }
            if(rec){
                label("再走 "+(n-step)+" 步，分身在起点出现。",889,191,15,WHITE);
                label("第 "+(n+1)+" 至 "+(2*n)+" 步重放这些方向。",889,217,15,FADE);
            }else if(!frozen){
                int move=log>>>(active*3)&7;
                bold("分身下一条指令    "+(move<=4?MOVES[move]:""),889,191,16,MINT);
                label("踩到踏板也会回放到第 "+(2*n)+" 步。",889,217,15,WHITE);
            }else{
                label(n+" 条指令已全部回放。",889,191,15,WHITE);
                label("分身不再走动，但仍会下落。",889,217,15,FADE);
            }
            line(238);label("本关提示",889,270,15,FADE);
            label(GOAL[level][0],889,302,17,WHITE);
            label(GOAL[level][1],889,329,17,WHITE);
            line(355);label("机关状态",889,391,15,FADE);
            String grid=Art.grid[level];
            int row=0;
            if(grid.indexOf('v')>=0)status(row++,"A","蓝色翻板",BLUE,(pressed&1)!=0,"已收起","可站立");
            else if(grid.indexOf('=')>=0)status(row++,"A","蓝色光桥",BLUE,(pressed&1)!=0,"已架起","未架起");
            else if(grid.indexOf('A')>=0)door(row++,'A',"蓝色闸门",BLUE,(pressed&1)!=0,grid);
            if(grid.indexOf('+')>=0)status(row++,"B","粉色光桥",PINK,(pressed&2)!=0,"已架起","未架起");
            else if(grid.indexOf('B')>=0)door(row++,'B',"粉色闸门",PINK,(pressed&2)!=0,grid);
            if(grid.indexOf('X')>=0)status(row,">","传送通道",0xd194ff,true,"已连通","");
            line(534);
            g.drawImage(Art.get("p"),878,540,68,68,null);label("本体",941,576,16,WHITE);
            g.drawImage(Art.get("g"),984,540,68,68,null);label("分身",1046,576,16,MINT);
        }
        void line(int y){box(889,y,240,1,LINE);}
        void door(int row,char gate,String name,int c,boolean on,String grid){
            boolean occupied=(p<160&&grid.charAt(p)==gate)||(echo<160&&grid.charAt(echo)==gate);
            status(row,String.valueOf(gate),name,c,on,"已开启",occupied?"可走出":"已关闭");
        }
        void status(int row,String tag,String name,int c,boolean on,String yes,String no){
            int y=411+36*row;
            box(889,y,21,21,c);mid(tag,899,y+16,17,INK);
            label(name,920,y+17,15,0xd7e1f1);label(on?yes:no,1079,y+17,15,on?MINT:FADE);
        }
        void footer(){
            box(0,608,1152,40,0x111b30);box(0,608,1152,1,LINE);
            String[] btn={"","","","","","Z  撤销","R  重试","B  返回"};
            for(int i=0;i<8;i++){
                int x=BTN_X[i],w=BTN_W[i];
                if(i==4){mid("方向键 / WASD",x+w/2,633,14,FADE);continue;}
                boolean held=d.held==i+1||d.down.contains(i+1);
                box(x,614,w,28,held?MINT:0x202d44);
                border(x,614,w,28,held?MINT:0x495b75,1);
                if(i<4)arrow(i+1,x+w/2,628,held?INK:WHITE);
                else mid(btn[i],x+w/2,633,14,held?INK:0xe3eaf5);
            }
            if(hint>0&&hint<HINT.length&&mode==3)mid(HINT[hint],948,634,16,PINK);
            else mid("本体到达金色舱门即通关",1029,634,15,GOLD);
        }
        void result(){
            g.setColor(new Color(3,9,24,154));g.fillRect(0,68,864,540);
            boolean won=mode==4;
            int color=won?MINT:PINK;
            box(176,215,512,242,0x0e192c);border(176,215,512,242,0x395068,2);
            box(176,215,512,4,color);
            String head=won?(level==10?(mask==1023?"十关全部完成":"回响抵达终点"):"成功抵达出口"):"时间线断裂";
            mid(head,432,283,33,color);
            mid(won?"第 "+pad(level)+" 关    ·    本次 "+step+" 步    ·    最佳 "+best+" 步":
                (hint<HINT.length?HINT[hint]:"请重试"),432,328,19,WHITE);
            box(226,363,194,55,color);
            mid(won?(level==10?"Enter   返回选关":"Enter   进入下一关"):"Z   撤销这一步",323,397,17,INK);
            border(444,363,194,55,LINE,2);mid("R   重新挑战",541,397,17,WHITE);
        }
    }
}
