package com.bruno.smash;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/** Exercita a simulação autoritativa pelos mesmos update/damage usados em treino e LAN. */
public final class PowerupRegression {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
    private static void equal(float actual, float expected, String label) {
        check(Math.abs(actual - expected) < .002f, label + ": " + actual + " != " + expected);
    }
    private static Game setup(boolean enabled, boolean bot) {
        Game g = new Game();
        g.training = bot;
        g.powerupsEnabled = enabled;
        g.addPlayer("Jogador", 0, false);
        g.addPlayer("Outro", 1, bot);
        g.addPlayer("Terceiro", 2, false);
        g.startMatch();
        g.phase = Game.PH_FIGHT;
        return g;
    }
    private static void seed(Game g, long seed) throws ReflectiveOperationException {
        Field rnd = Game.class.getDeclaredField("rnd");
        rnd.setAccessible(true);
        ((Random) rnd.get(g)).setSeed(seed);
    }
    private static void tick(Game g, int n) {
        for (int i = 0; i < n; i++) g.update(.05f);
    }
    private static float untilSpawn(Game g) {
        for (int i = 1; i <= 202; i++) {
            g.update(.05f);
            if (!g.powerups.isEmpty()) return i * .05f;
        }
        throw new AssertionError("power-up não apareceu no intervalo");
    }
    private static void place(Game g, int type, Game.Robot r) {
        g.powerups.clear();
        g.powerups.add(new Game.Powerup(type, r.x, r.y, Game.Powerup.LIFETIME));
    }
    private static float clearance(Game.Obstacle o, float x, float y) {
        float dx = o.offset(x-o.x, Game.Obstacle.HORIZONTAL);
        float dy = o.offset(y-o.y, Game.Obstacle.VERTICAL);
        float radius = o.type == Game.Obstacle.FIRE ? Game.Obstacle.PAD_RADIUS : o.radius();
        return (float)Math.hypot(dx,dy) - radius;
    }
    private static float robotDistance(Game g, float x, float y) {
        float nearest = Float.POSITIVE_INFINITY;
        for (Game.Robot r : g.robots)
            if (r != null && r.alive)
                nearest = Math.min(nearest, (float)Math.hypot(x-r.x,y-r.y));
        return nearest;
    }
    private static void testSpawn() throws Exception {
        Game g = setup(true, false);
        seed(g, 19710428L);
        Set<Integer> kinds = new HashSet<>();
        Set<Integer> delays = new HashSet<>();
        for (int n = 0; n < 15; n++) {
            g.startRound();
            g.phase = Game.PH_FIGHT;
            g.obstacles.clear();
            g.obstacles.add(new Game.Obstacle(Game.Obstacle.HORIZONTAL, 800, 370));
            g.obstacles.add(new Game.Obstacle(Game.Obstacle.FIRE, 1220, 740));
            g.obstacles.add(new Game.Obstacle(Game.Obstacle.SPIKES, 470, 500));
            float delay = untilSpawn(g);
            check(delay >= 4.99f && delay <= 10.11f, "intervalo randômico válido");
            delays.add(Math.round(delay*20f));
            check(g.powerups.size()==1, "um item ativo");
            Game.Powerup p = g.powerups.get(0);
            kinds.add(p.type);
            equal(p.life,Game.Powerup.LIFETIME,"vida temporal do item");
            float distance = robotDistance(g,p.x,p.y);
            check(distance > Game.Powerup.MIN_ROBOT_DISTANCE, "longe de todos os robôs");
            float margin=Game.WALL+46+Game.Powerup.RADIUS;
            check(p.x >= margin && p.x <= Game.ARENA_W-margin &&
                p.y >= margin && p.y <= Game.ARENA_H-margin,"posse acessível no piso");
            for (Game.Obstacle o : g.obstacles)
                check(clearance(o,p.x,p.y)>=46+Game.Powerup.RADIUS,"longe de obstáculo");
            // Compara com uma malha independente para confirmar que a escolha
            // não é só aleatória ou distante de um único robô.
            float best=0;
            for (float y=margin+6; y<=Game.ARENA_H-margin-6; y+=25) {
                for (float x=margin+6; x<=Game.ARENA_W-margin-6; x+=25) {
                    boolean clear=true;
                    for (Game.Obstacle o : g.obstacles)
                        if (clearance(o,x,y)<46+Game.Powerup.RADIUS+8) { clear=false; break; }
                    if (clear) best=Math.max(best,robotDistance(g,x,y));
                }
            }
            check(distance>=best-40,"ponto quase ótimo (maximin) dentro da arena");
            tick(g,119);
            check(g.powerups.contains(p),"item não expirou cedo");
            tick(g,2);
            check(g.powerups.isEmpty(),"item não coletado desaparece");
        }
        check(kinds.contains(Game.Powerup.HEALTH)&&kinds.contains(Game.Powerup.SHIELD),
            "ambos os tipos sorteados");
        check(delays.size()>3,"intervalos variam");
    }

    private static void testPickup() {
        Game g=setup(true,false);
        Game.Robot a=g.robots[0], b=g.robots[1];
        a.hp=a.maxHp-40;
        place(g,Game.Powerup.HEALTH,a);
        tick(g,1);
        equal(a.hp,a.maxHp-40+Game.Powerup.HEAL,"cura pequena");
        check(g.powerups.isEmpty(),"item coletado removido");
        check(g.events.stream().anyMatch(e->e.code==Game.EV_PICKUP_HEALTH&&e.slot==0),
            "evento de cura");
        b.hp=b.maxHp-3;
        place(g,Game.Powerup.HEALTH,b);
        tick(g,1);
        equal(b.hp,b.maxHp,"cura limitada à vida máxima");
        check(g.powerups.isEmpty(),"outro jogador pode coletar");
        place(g,Game.Powerup.HEALTH,b);
        tick(g,1);
        equal(b.hp,b.maxHp,"não dá vida extra além do máximo");
        place(g,Game.Powerup.SHIELD,b);
        tick(g,1);
        equal(b.pickupShield,Game.Powerup.SHIELD_HP,"reserva do escudo");
        equal(b.pickupShieldTime,Game.Powerup.SHIELD_SECONDS,"prazo do escudo");
        float hp=b.hp, pool=b.pickupShield;
        g.damage(b,10,0);
        equal(b.hp,hp-10*(1-Game.Powerup.SHIELD_MITIGATION),"mitigação parcial");
        equal(b.pickupShield,pool-10*Game.Powerup.SHIELD_MITIGATION,"reserva gasta com impacto");
        hp=b.hp; pool=b.pickupShield;
        g.damage(b,40,0);
        equal(b.hp,hp-40+pool,"golpe forte consome toda a reserva");
        equal(b.pickupShield,0,"escudo esgotado");
        equal(b.pickupShieldTime,0,"prazo encerrado");
        hp=b.hp;
        g.damage(b,7,0);
        equal(b.hp,hp-7,"sem proteção após esgotar");
        place(g,Game.Powerup.SHIELD,b);
        tick(g,1);
        float time=b.pickupShieldTime;
        tick(g,Math.round(time/.05f)+2);
        equal(b.pickupShield,0,"escudo expira mesmo sem impacto");
        equal(b.shieldTime,0,"escudo coletável separado de Tesla");
        // O próximo round não herda itens nem escudos.
        place(g,Game.Powerup.SHIELD,b);
        tick(g,1);
        place(g,Game.Powerup.HEALTH,a);
        g.startRound();
        check(g.powerups.isEmpty(),"reinício limpa itens");
        equal(g.robots[1].pickupShield,0,"reinício limpa reserva");
        equal(g.robots[1].pickupShieldTime,0,"reinício limpa prazo");

        Game bot=setup(true,true);
        Game.Robot r=bot.robots[1]; r.hp=r.maxHp-20;
        place(bot,Game.Powerup.HEALTH,r);
        tick(bot,1);
        equal(r.hp,r.maxHp-20+Game.Powerup.HEAL,"bot também coleta");
    }
    private static void testDisabledAndDead() {
        Game g=setup(false,false);
        tick(g,650);
        check(g.powerups.isEmpty(),"não gera desativado");
        Game.Robot r=g.robots[0];
        r.hp=r.maxHp-50;
        place(g,Game.Powerup.HEALTH,r);
        tick(g,1);
        equal(r.hp,r.maxHp-50,"desativado impede coleta");
        check(g.powerups.isEmpty(),"desativado remove item remanescente");

        g=setup(true,false);
        r=g.robots[0]; r.alive=false;r.hp=0;
        place(g,Game.Powerup.SHIELD,r);
        tick(g,1);
        equal(r.pickupShield,0,"robô morto não coleta");
        check(!g.powerups.isEmpty(),"item continua para outros");
    }
    public static void main(String[] args) throws Exception {
        testSpawn(); testPickup(); testDisabledAndDead();
        System.out.println("OK - power-ups: sorteio, maximin, expiração, cura, bots, escudo e reset");
    }
}
