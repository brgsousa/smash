package com.bruno.smash;

import javax.swing.SwingUtilities;
import java.nio.file.Files;

public final class SettingsRegression extends DesktopRegression {
    static void run()throws Exception {
        app=new MainActivity();app.prefs.edit().putBoolean("nome_escolhido",true).putBoolean("mudo",true).apply();
        app.initialize();panel=app.surface;panel.setSize(960,540);
        NetworkDiagnostic other=new NetworkDiagnostic();
        try{
            render(null);click(.275,.951,1);render("settings-960");
            check(get("screen").toString().equals("SETTINGS"),"abre configurações");
            click(.263,.432,1);click(.15,.647,1);
            int music=(int)get("musicVolume"), effects=(int)get("effectsVolume");
            check(music>=40&&music<=60,"slider música: "+music);
            check(effects<20,"slider efeitos: "+effects);
            check(app.prefs.getInt("volume_musica",-1)==music&&app.prefs.getInt("volume_efeitos",-1)==effects,"persistência dos dois");
            click(.643,.365,1);check(!(boolean)get("advancedGraphics"),"gráficos simples");
            check(!app.prefs.getBoolean("graficos_avancados",true),"qualidade salva");
            click(.847,.365,1);check((boolean)get("advancedGraphics"),"gráficos avançados");
            click(.745,.625,1);render("diagnostic-idle");
            NetworkDiagnostic d=(NetworkDiagnostic)get("diagnostic");
            click(.185,.245,1);render(null);
            check(d.snapshot().running&&d.snapshot().host,"servidor UDP inicia via botão");
            other.startClient("127.0.0.1");
            Thread.sleep(1000);
            render("diagnostic-host");
            check(d.snapshot().received>5&&d.snapshot().avgMs>=0,"servidor recebe telemetria cliente");
            click(.815,.245,1);check(!d.snapshot().running,"parar servidor");
            other.close();
            render(null);
            click(.5,.245,1);render("diagnostic-keypad");
            click(.5,.94,1);
            click(.32,.394,1);render(null);click(.84,.94,1);render("diagnostic-invalid-ip");
            check(!d.snapshot().running&&d.snapshot().sent==0&&d.snapshot().elapsedMs==0
                    &&((String)get("diagnosticError")).contains("IPv4"),"IP inválido não mostra estatísticas antigas");
            click(.5,.245,1);render(null);click(.5,.94,1);
            for(int i: new int[]{0,1,6,9,10,9,10,9,0}){
                click(.32+(i%3)*.18,.394+(i/3)*.125,1);
            }
            check(get("diagnosticAddress").equals("127.0.0.1"),"entrada de IP compartilhada");
            render(null);
            other.startHost();click(.84,.94,1);Thread.sleep(1000);render("diagnostic-client");
            check(d.snapshot().running&&!d.snapshot().host&&d.snapshot().received>5,"cliente recebe ecos reais");
            app.back();check(!d.snapshot().running&&get("screen").toString().equals("SETTINGS"),"voltar fecha socket");
            app.back();render(null);
            click(.275,.951,1);panel.setSize(1920,1080);render("settings-1920");
            check((int)get("musicVolume")==music&&(int)get("effectsVolume")==effects,"preferências preservadas");
            app.closeGame();app=new MainActivity();app.initialize();panel=app.surface;
            check((int)get("musicVolume")==music&&(int)get("effectsVolume")==effects&&(boolean)get("advancedGraphics"),"preferências após reiniciar");
        }finally{other.close();app.closeGame();}
    }
    public static void main(String[] args)throws Exception{
        System.setProperty("user.home",Files.createTempDirectory("smash-settings").toString());
        SwingUtilities.invokeAndWait(()->{try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}});
        System.out.println("OK - configurações, volumes, gráficos, servidor e cliente UDP pela interface e persistência");
        System.exit(0);
    }
}
