package com.bruno.smash;

import javax.swing.SwingUtilities;
import java.nio.file.Files;

/** Exercita telas compartilhadas, simulando operação exclusiva do Android. */
public final class UpdateMenuRegression extends DesktopRegression {
    static int manual,entered,exits;
    static void menu()throws Exception{
        app=new MainActivity(){
            @Override boolean supportsUpdates(){return true;}
            @Override void checkUpdates(){manual++;}
            @Override void exitApplication(){exits++;}
            @Override void updateMenuEntered(){entered++;}
        };
        app.prefs.edit().putBoolean("nome_escolhido",true).putBoolean("mudo",true).apply();
        app.initialize();panel=app.surface;panel.setSize(960,540);
        synchronized(get("stateLock")){
            check(!app.updateMenuAvailable(),"menu inicial sem verificador");
            render("menu-atualizacoes");
            click(.275,.951,1);
            check(app.updateMenuAvailable()&&entered==1,"configurações permitem verificador");
            render("configuracoes");
            click(.745,.748,1);
            check(manual==1,"botão atualização chama o verificador");
            app.back();render(null);
            click(.465,.951,1);
            check(exits==1&&manual==1,"SAIR DO JOGO chama encerramento");
            click(.5,.73,1);
            check(!app.updateMenuAvailable(),"configuração do treino não oferece atualização");
            render(null);
            click(.5,.905,1);
            check(!app.updateMenuAvailable(),"não interrompe partida");
            app.back();render(null);
            check(!app.updateMenuAvailable(),"retorno ao menu sem consulta");
            click(.275,.951,1);render(null);
            click(.745,.748,1);
            check(manual==2,"verificação manual disponível novamente");
            app.back();render(null);click(.465,.951,1);
            check(exits==2,"botão sair disponível novamente");
        }
        app.closeGame();
    }
    public static void main(String[] args)throws Exception{
        System.setProperty("user.home",Files.createTempDirectory("smash-update-menu").toString());
        SwingUtilities.invokeAndWait(()->{try{menu();}catch(Throwable t){t.printStackTrace();System.exit(1);}});
        System.out.println("OK - atualizações exclusivamente dentro de configurações");
        System.exit(0);
    }
}
