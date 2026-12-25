package com.bruno.smash;
public class BotFillRegression {
    static void check(boolean v,String label){if(!v)throw new AssertionError(label);}
    public static void main(String[] args){
        Game g=new Game();
        g.addPlayer("Host",0,false).ready=true;
        g.startPreparation();check(g.updatePreparation(0)==Game.PREP_CONTINUA,"somente humanos exige dois");
        g.cancelPreparation();
        g.fillBots=true;
        check(g.playerCount()==1&&g.freeSlot()==1,"vagas livres antes da partida");
        g.startPreparation();check(g.updatePreparation(0)==Game.PREP_COMECA,"host pode iniciar com bots");
        g.startMatch();
        check(g.playerCount()==4&&g.humanPlayerCount()==1&&g.connectedHumans()==1&&!g.rankedMatch,"três bots sem pontuação");
        for(int i=1;i<4;i++)check(g.players[i].ai&&g.players[i].ready&&g.players[i].deviceId.isEmpty()&&g.robots[i]!=null,"bot sem identidade ou ACK");
        g.clearFillBots();check(g.playerCount()==1&&g.freeSlot()==1,"revanche reabre vagas");
        g.phase=Game.PH_LOBBY;
        g.addPlayer("Humano",2,false).ready=true;
        g.startPreparation();check(g.updatePreparation(0)==Game.PREP_COMECA,"dois humanos prontos");
        g.startMatch();check(g.playerCount()==4&&g.humanPlayerCount()==2&&g.rankedMatch&&!g.players[1].ai,"preenche apenas vagas livres");
        g.clearFillBots();g.fillBots=false;
        g.startMatch();check(g.playerCount()==2&&g.robots[2]==null&&g.robots[3]==null,"desativado mantém vagas vazias");
        System.out.println("OK - vagas livres, bots no início, revanche, humanos e opção desativada");
    }
}
