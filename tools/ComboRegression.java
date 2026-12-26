package com.bruno.smash;
public class ComboRegression {
    static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
    static boolean ev(Game g,int code){for(Game.Event e:g.events)if(e.code==code && e.slot==0)return true;return false;}
    static void activate(Game g){g.setInput(0,0,0,false,false,false,true);g.update(.02f);}
    public static void main(String[] args){
        for(int type=0;type<4;type++){
            Game g=SuperRegression.setup(type,type==1?705:type==2?1250:805,500);
            Game.Robot r=g.robots[0],o=g.robots[1];
            r.hp=r.maxHp-25;
            r.cd1=0;r.cd2=2;r.cd3=5;
            g.events.clear();
            activate(g);
            check(ev(g,Game.EV_COMBO)&&r.cd4==Game.COMBO_CD,"combo "+type);
            check(r.cd1==0&&Math.abs(r.cd2-1.98f)<.001&&Math.abs(r.cd3-4.98f)<.001,"recargas preservadas "+type);
            switch(type){
                case 0: check(r.sawTime>0&&r.vx>0&&o.vx<0&&ev(g,Game.EV_SAW)&&ev(g,Game.EV_TURBO)&&ev(g,Game.EV_VORTEX),"triturador 3 poderes");break;
                case 1: check(r.shieldTime>0&&r.hammerAge>=0&&r.comboWave,"martelo prepara e protege"); SuperRegression.tick(g,.4f);check(ev(g,Game.EV_HAMMER)&&ev(g,Game.EV_WAVE)&&o.hp<o.maxHp-48&&!r.comboWave,"martelo impacto e onda");break;
                case 2: check(g.projectiles.size()==1&&g.mines.size()==1&&r.x>700&&ev(g,Game.EV_BLINK),"lançador 3 poderes");break;
                case 3: check(r.hp>r.maxHp-25&&o.hp<=o.maxHp-44&&o.stunTime>0&&r.shieldTime>0&&ev(g,Game.EV_DRAIN)&&ev(g,Game.EV_TESLA)&&ev(g,Game.EV_EMP),"tesla 3 poderes");break;
            }
            g.events.clear();activate(g);check(!ev(g,Game.EV_COMBO),"impede repetição");
            r.cd4=.01f;g.events.clear();activate(g);check(ev(g,Game.EV_COMBO),"recarga permite novamente");
            g.events.clear();r.cd4=0;r.stunTime=1;activate(g);check(!ev(g,Game.EV_COMBO)&&r.cd4==0,"atordoado não usa");
        }
        // Todos carregados antes do combo: os três continuam disponíveis, e
        // cada outro botão inicia somente a própria recarga quando acionado.
        for(int type=0;type<4;type++){
            Game ready=SuperRegression.setup(type,type==1?705:type==2?1250:805,500);
            Game.Robot bot=ready.robots[0];
            activate(ready);
            check(bot.cd1<=0&&bot.cd2<=0&&bot.cd3<=0&&bot.cd4==Game.COMBO_CD,"todos prontos após combo "+type);
            ready.setInput(0,0,0,true,false,false,false);ready.update(.02f);
            check(bot.cd1==Game.CD1[type]&&bot.cd2<=0&&bot.cd3<=0,"poder 1 ainda utilizável "+type);
            if(type==1){
                check(bot.queuedHammer&&bot.comboWave,"segunda martelada não cancela combo");
                ready.events.clear();
                SuperRegression.tick(ready,1.4f);
                int hits=0;for(Game.Event e:ready.events)if(e.code==Game.EV_HAMMER&&e.slot==0)hits++;
                check(hits==2,"dois impactos do martelo");
            }
            ready.setInput(0,0,0,false,true,false,false);ready.update(.02f);
            check(bot.cd2==Game.CD2[type]&&bot.cd3<=0,"poder 2 ainda utilizável "+type);
            if(type==2){bot.x=600;bot.y=500;bot.angle=0;ready.robots[1].x=1250;ready.robots[1].y=500;}
            if(type==3){ready.robots[1].x=bot.x+205;ready.robots[1].y=bot.y;ready.robots[1].hp=125;}
            ready.setInput(0,0,0,false,false,true,false);ready.update(.02f);
            check(bot.cd3==Game.CD3[type],"poder 3 ainda utilizável "+type);
        }
        Game g=SuperRegression.setup(2,900,500);
        g.obstacles.add(new Game.Obstacle(Game.Obstacle.SPIKES,750,500));
        for(int n=0;n<3;n++){Game.Mine m=new Game.Mine();m.owner=0;m.x=200;m.y=200+n*80;g.mines.add(m);}
        activate(g);check(g.robots[0].x==600&&g.mines.size()==3&&ev(g,Game.EV_MISSILE),"limites físicos preservados");
        for(int type=0;type<4;type++){
            g=SuperRegression.setup(type,type==1?710:type==2?920:810,500);
            g.training=true;g.botDifficulty=Game.BotDifficulty.HARD;g.players[0].ai=true;
            g.robots[0].hp-=30;
            if(type==2){g.robots[0].angle=g.robots[0].rangle=(float)Math.PI;}
            try {
                java.lang.reflect.Field f=Game.class.getDeclaredField("rnd");f.setAccessible(true);
                ((java.util.Random)f.get(g)).setSeed(0);
            }catch(Exception e){throw new AssertionError(e);}
            // Reset individual cooldowns and positions between controlled AI decisions.
            for(int k=0;k<30&&g.robots[0].cd4==0;k++){
                Game.Robot bot=g.robots[0];bot.aiThink=0;bot.cd1=bot.cd2=bot.cd3=0;
                bot.x=600;bot.y=500;bot.vx=bot.vy=0;bot.angle=type==2?(float)Math.PI:0;
                g.robots[1].x=type==1?710:type==2?920:810;g.robots[1].y=500;
                g.robots[1].vx=g.robots[1].vy=0;g.robots[1].hp=g.robots[1].maxHp;
                g.update(.02f);
            }
            check(g.robots[0].cd4>0,"IA usa combo "+type);
        }
        // Cronômetro do combo é reiniciado no novo round e não interfere no tempo global.
        System.out.println("OK - combo para todos, recargas independentes e limites físicos");
    }
}
