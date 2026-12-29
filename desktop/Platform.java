package com.bruno.smash;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.MotionEvent;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.HashSet;
import java.util.Properties;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Janela e serviços locais. O loop e o layout são os mesmos do Android. */
abstract class Platform {
    static final boolean DESKTOP = true;
    final Ui ui = new Ui();
    final Settings prefs = new Settings();
    private JFrame frame;
    Surface surface;
    boolean requestAddress() { return false; }
    abstract void initialize();
    abstract void resumeGame();
    abstract void pauseGame();
    abstract void closeGame();
    abstract boolean back();
    abstract void controls(float x,float y,boolean first,boolean second,boolean third,boolean fourth);
    abstract void confirmarNome(String nome,boolean primeiraVez);

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                Platform app = new MainActivity();
                app.open();
            } catch (Throwable e) {
                e.printStackTrace();
                JOptionPane.showMessageDialog(null, "Erro ao iniciar o S.M.A.S.H.\n" + e);
                System.exit(1);
            }
        });
    }

    private void open() {
        frame = new JFrame("S.M.A.S.H.  •  v" + Game.VERSION + "   |   WASD: mover    J/K/L/U ou mouse: poderes    Esc: voltar");
        frame.setIconImage(new ImageIcon(getClass().getResource("/drawable-nodpi/ic_launcher.png")).getImage());
        initialize();
        JPanel panel = new JPanel(null) {
            @Override public void doLayout() {
                double scale = Math.min(getWidth()/16.0, getHeight()/9.0);
                int w = (int)(16*scale), h = (int)(9*scale);
                surface.setBounds((getWidth()-w)/2,(getHeight()-h)/2,w,h);
            }
        };
        panel.setBackground(Color.BLACK);
        panel.add(surface);
        frame.setContentPane(panel);
        Rectangle area = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int w = Math.min(1280, Math.min(area.width-60,(area.height-90)*16/9));
        panel.setPreferredSize(new Dimension(w,w*9/16));
        frame.setMinimumSize(new Dimension(640,400));
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { exit(); }
            @Override public void windowIconified(WindowEvent e) { pauseGame(); }
            @Override public void windowDeiconified(WindowEvent e) { resumeGame(); }
        });
        frame.setVisible(true);
        surface.requestFocusInWindow();
        resumeGame();
    }

    private void exit() {
        closeGame();
        frame.dispose();
        System.exit(0);
    }

    void setContentView(Surface view) { surface = view; }
    // Java2D/Quartz already use pre-rendered assets; shared Canvas
    // effect quality is controlled by MainActivity on these platforms.
    void setAdvancedGraphics(boolean advanced){}
    float controlDensity() { return 1f; }
    boolean supportsUpdates(){return false;}
    void setLanLatencyMode(boolean enabled){}
    boolean lanLatencyModeRequested(){return false;}
    boolean supportsExit(){return true;}
    void exitApplication(){exit();}
    void checkUpdates(){}
    void updateMenuEntered(){}
    boolean drawArena3D(ArenaScene scene) { return false; }
    Bitmap image(String name) {
        try { return new Bitmap(ImageIO.read(getClass().getResource("/drawable-nodpi/"+name+".png"))); }
        catch (IOException e) { throw new UncheckedIOException(e); }
    }

    static class Surface extends JPanel {
        private final HashSet<Integer> held = new HashSet<>();
        private final Platform app;
        private BufferedImage buffer;
        Surface(Platform app) {
            this.app = app;
            setDoubleBuffered(false);
            setFocusable(true);
            addFocusListener(new FocusAdapter() {
                @Override public void focusLost(FocusEvent e) { held.clear(); send(false,false); }
            });
            addKeyListener(new KeyAdapter() {
                @Override public void keyPressed(KeyEvent e) {
                    int key = e.getKeyCode();
                    if (!held.add(key)) return;
                    if (key == KeyEvent.VK_ESCAPE) {
                        held.clear();
                        if (!app.back()) app.exit();
                    } else send(key == KeyEvent.VK_J,key == KeyEvent.VK_K,key == KeyEvent.VK_L,key == KeyEvent.VK_U);
                }
                @Override public void keyReleased(KeyEvent e) {
                    held.remove(e.getKeyCode());
                    send(false,false);
                }
            });
            addMouseListener(new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    requestFocusInWindow();
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        if (!onTouchEvent(new MotionEvent(e.getX(),e.getY()))) send(true,false);
                    } else if (SwingUtilities.isRightMouseButton(e)) send(false,true);
                }
            });
        }
        private int down(int code) { return held.contains(code) ? 1 : 0; }
        private void send(boolean first,boolean second) {send(first,second,false,false);}
        private void send(boolean first,boolean second,boolean third,boolean fourth) {
            int x = down(KeyEvent.VK_D)-down(KeyEvent.VK_A);
            int y = down(KeyEvent.VK_S)-down(KeyEvent.VK_W);
            float len = (float)Math.max(1,Math.hypot(x,y));
            app.controls(x/len,y/len,first,second,third,fourth);
        }
        boolean onTouchEvent(MotionEvent e) { return false; }
        protected void onDraw(Canvas c) {}
        void postInvalidate() { repaint(); }
        @Override protected void paintComponent(Graphics g) {
            var screen = (Graphics2D)g;
            var t = screen.getTransform();
            int x = (int)Math.round(t.getTranslateX()), y = (int)Math.round(t.getTranslateY());
            int w = (int)Math.round(t.getTranslateX()+getWidth()*t.getScaleX()) - x;
            int h = (int)Math.round(t.getTranslateY()+getHeight()*t.getScaleY()) - y;
            if (w <= 0 || h <= 0) return;
            // Misturar formas suavizadas e sprites diretamente na superfície
            // acelerada pode exigir leituras da GPU. Envie só o quadro pronto.
            if (buffer == null || buffer.getWidth() != w || buffer.getHeight() != h) {
                buffer = new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
                buffer.setAccelerationPriority(0);
            }
            var frame = buffer.createGraphics();
            try {
                frame.scale((double)w/getWidth(),(double)h/getHeight());
                frame.setClip(0,0,getWidth(),getHeight());
                onDraw(new Canvas(frame));
            } finally { frame.dispose(); }
            // O buffer já está na resolução física, inclusive em DPI fracionário.
            screen.setTransform(new AffineTransform());
            try { screen.drawImage(buffer,x,y,null); }
            finally { screen.setTransform(t); }
        }
    }

    static class Ui {
        void post(Runnable action) { SwingUtilities.invokeLater(action); }
        void postDelayed(Runnable action,int delay) {
            Timer t = new Timer(delay,e -> action.run());
            t.setRepeats(false);
            t.start();
        }
    }

    void toast(String msg) { ui.post(() -> JOptionPane.showMessageDialog(frame,msg,"S.M.A.S.H.",JOptionPane.INFORMATION_MESSAGE)); }
    String sugerirNicknameDoAparelho() { return null; }
    void mostrarDialogoNickname(boolean first,String initial,boolean suggested) {
        // O diálogo modal nunca deve bloquear a trava da simulação.
        ui.post(() -> {
            while (true) {
                String input = (String)JOptionPane.showInputDialog(frame,"Seu nickname (até 14 caracteres)",
                    first ? "Bem-vindo ao S.M.A.S.H.!" : "Editar nickname",JOptionPane.PLAIN_MESSAGE,null,null,initial);
                if (input == null) {
                    if (first) exit();
                    return;
                }
                String name = Nickname.resolverConfirmacao(input,initial);
                if (name != null) { confirmarNome(name,first); return; }
            }
        });
    }

    File getFilesDir() { return prefs.dir.toFile(); }
    void mostrarErroAnteriorSeHouver() {
        File log = new File(getFilesDir(),"ultimo_erro.txt");
        if (log.isFile() && log.renameTo(new File(getFilesDir(),"erro_anterior.txt")))
            toast("Erro na sessão anterior. Consulte erro_anterior.txt em " + getFilesDir());
    }

    static class Settings {
        final Path dir = Path.of(System.getProperty("user.home"),".smash");
        private final Path file = dir.resolve("jogo.properties");
        private final Properties data = new Properties();
        Settings() {
            try {
                Files.createDirectories(dir);
                if (Files.exists(file)) try (var in = Files.newInputStream(file)) { data.load(in); }
            } catch (IOException e) { throw new UncheckedIOException(e); }
        }
        boolean contains(String k) { return data.containsKey(k); }
        String getString(String k,String def) { return data.getProperty(k,def); }
        int getInt(String k,int def) { return Integer.parseInt(getString(k,""+def)); }
        boolean getBoolean(String k,boolean def) { return Boolean.parseBoolean(getString(k,""+def)); }
        Settings edit() { return this; }
        Settings putString(String k,String v) { data.setProperty(k,v); return this; }
        Settings putInt(String k,int v) { return putString(k,""+v); }
        Settings putBoolean(String k,boolean v) { return putString(k,""+v); }
        synchronized void apply() {
            Path tmp = dir.resolve("jogo.tmp");
            try {
                try (var out = Files.newOutputStream(tmp)) { data.store(out,"S.M.A.S.H."); }
                Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) { throw new UncheckedIOException(e); }
        }
    }
}
