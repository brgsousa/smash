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
        g.startPreparation();check(g.updatePreparation(0)==Game.PREP_CONTINUA,"bots não substituem o segundo humano");
        check(!g.startMatch()&&g.playerCount()==1&&g.robots[0]==null,"core bloqueia início solo com bots");
        g.phaseTimer=0;check(g.updatePreparation(.1f)==Game.PREP_CANCELA,"perda do segundo humano cancela preparo");
        g.cancelPreparation();
        g.phase=Game.PH_LOBBY;
        g.addPlayer("Humano",2,false).ready=true;
        g.startPreparation();check(g.updatePreparation(0)==Game.PREP_COMECA,"dois humanos prontos");
        check(g.startMatch(),"dois humanos podem iniciar");check(g.playerCount()==4&&g.humanPlayerCount()==2&&g.rankedMatch&&!g.players[1].ai,"preenche apenas vagas livres");
        for(int i=2;i<4;i++)check(g.players[i].ai&&g.players[i].ready&&g.players[i].deviceId.isEmpty()&&g.robots[i].maxHp==2*Game.TYPE_HP[g.robots[i].type],"bots com dobro de vida");
        g.clearFillBots();g.fillBots=false;
        g.startMatch();check(g.playerCount()==2&&g.robots[2]==null&&g.robots[3]==null,"desativado mantém vagas vazias");
        System.out.println("OK - vagas livres, bots no início, revanche, humanos e opção desativada");
    }
}
