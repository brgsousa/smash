package com.bruno.smash;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Simulação autoritativa do S.M.A.S.H. (roda no host; no treino, no próprio aparelho). */
public class Game {
    public static final String VERSION = "3.9";
    public static final int VERSION_CODE = 30;
    public static final float ARENA_W = 1600f, ARENA_H = 1000f, WALL = 52f;
    public static final int MAX_PLAYERS = 4;

    public static final int PH_LOBBY = 0, PH_COUNTDOWN = 1, PH_FIGHT = 2, PH_ROUND_END = 3, PH_MATCH_END = 4;
    /** Preparação (v1.6): host tocou INICIAR, todos têm até 15 s no lobby
     *  para escolher o robô e aceitar; quem não aceitar entra forçado com
     *  o robô selecionado. A tela continua sendo o lobby. */
    public static final int PH_PREP = 5;
    public static final float PREP_SECONDS = 15f;
    // Retornos de updatePreparation()
    public static final int PREP_CONTINUA = 0, PREP_COMECA = 1, PREP_CANCELA = 2;

    // Tipos de robo: nome, vida, velocidade, massa, raio
    public static final String[] TYPE_NAMES = {"TRITURADOR", "MARTELO", "LANÇADOR", "TESLA"};
    public static final String[] TYPE_DESC = {
        "Serra frontal + Turbo", "Martelada frontal + Onda de choque",
        "Míssil teleguiado + Mina terrestre", "Arco elétrico + Pulso EMP"};
    public static final String[][] POWER_NAMES = {
        {"SERRA", "TURBO", "VÓRTICE"}, {"MARTELO", "ONDA", "FORTALEZA"}, {"MÍSSIL", "MINA", "SALTO"}, {"ARCO", "EMP", "DRENO"}};
    public static final String[] SUPER_DESC = {"Atrai inimigos", "Blindagem reforçada", "Salto instantâneo", "Rouba energia"};
    public static final float CD4 = 26f;
    /** Nome usado na versão 2.9; a recarga continua independente. */
    public static final float COMBO_CD = CD4;
    public static final float[] CD3 = {13f, 14f, 11f, 14f};
    public static final float VORTEX_RADIUS=320f, DRAIN_RADIUS=285f, BLINK_RANGE=300f, FORTRESS_SECONDS=3.5f;
    public static final float ARC_RADIUS = 330f, CHAIN_RADIUS = 260f, EMP_RADIUS = 270f;
    // A cabeça desce sobre uma área curta à frente, não ao redor do robô.
    public static final float HAMMER_REACH = 100f, HAMMER_RADIUS = 29f;
    public static final float HAMMER_IMPACT = .38f, HAMMER_DURATION = .88f;
    public static final float HAMMER_DAMAGE = 48f;
    public static float hammerPitch(float age) {
        float rest = 1.43f, raised = 1.75f, down = -.32f;
        if (age < 0 || age >= HAMMER_DURATION) return rest;
        if (age < .17f) return rest + (raised-rest)*smooth(age/.17f);
        if (age < HAMMER_IMPACT) {
            float t = (age-.17f)/(HAMMER_IMPACT-.17f);
            return raised+(down-raised)*t*t;
        }
        if (age < .48f) return down;
        return down+(rest-down)*smooth((age-.48f)/(HAMMER_DURATION-.48f));
    }
    private static float smooth(float t) { return t*t*(3f-2f*t); }
    public static final float[] TYPE_HP = {125f, 150f, 105f, 110f};
    public static final float[] TYPE_SPEED = {355f, 295f, 335f, 345f};
    public static final float[] TYPE_MASS = {1.1f, 1.5f, 1.0f, 1.0f};
    public static final float[] CD1 = {6f, 3.6f, 5f, 5f};
    public static final float[] CD2 = {5f, 8f, 6f, 9f};
    public static final int[] SLOT_COLORS = {0xFFDC2828, 0xFF286EF0, 0xFF28BE50, 0xFFF5BE1E};

    // Codigos de evento (som + efeito visual nos clientes)
    public static final int EV_HIT = 1, EV_EXPLOSION = 2, EV_SAW = 3, EV_TURBO = 4, EV_HAMMER = 5,
        EV_WAVE = 6, EV_MISSILE = 7, EV_MINE = 8, EV_TESLA = 9, EV_EMP = 10, EV_DAMAGE = 11,
        EV_COUNT = 12, EV_GO = 13, EV_VICTORY = 14, EV_MINE_BOOM = 15,
        EV_PICKUP_HEALTH = 16, EV_PICKUP_SHIELD = 17,
        EV_VORTEX=18, EV_FORTRESS=19, EV_BLINK=20, EV_DRAIN=21, EV_COMBO=22, EV_PICKUP_LIGHTNING=23, EV_LIGHTNING_STRIKE=24, EV_PICKUP_SLOW=25;

    public static class Player {
        public int slot; public String name = "?"; public int type = 0;
        public boolean ready = false, ai = false, connected = true;
        public int wins = 0;
        /** ID único de instalação do celular deste jogador (pontuação);
         *  vazio para IA/treino. Nunca aparece na tela. */
        public String deviceId = "";
        public Player(int slot) { this.slot = slot; }
    }

    public static class Robot {
        public int slot, type;
        public float x, y, vx, vy, angle;         // posicao simulada (host) / alvo (cliente)
        public boolean resetVisualPrediction; // Net marca saltos/novos rounds no cliente
        private boolean visualVelocityValid;
        private float visualVx,visualVy; // não transmitidos nem usados pela física do host
        public float rx, ry, rangle;              // posicao renderizada (interpolada no cliente)
        public float hp, maxHp;
        public boolean alive = true;
        public float cd1, cd2, cd3, cd4;                    // segundos restantes
        public float sawTime, shieldTime, stunTime, hitFlash;
        // Escudo coletável independente da habilidade de Tesla: reserva finita e prazo.
        public float pickupShield, pickupShieldTime, slowTime;
        public float hammerAge = -1f; // estado autoritativo da animação
        public float jx, jy;                      // input atual
        public boolean wantP1, wantP2, wantP3, wantP4;
        boolean comboWave, queuedHammer, queuedComboWave;
        public float aiThink, aiTx, aiTy;
        public float radius() { return 46f; }
    }

    public static class Projectile {
        public float x, y, vx, vy, angle, life; public int owner, target = -1;
    }

    public static class Mine {
        public float x, y, armTime; public int owner;
    }

    public static class Powerup {
        public static final int HEALTH = 0, SHIELD = 1, LIGHTNING = 2, SLOW = 3, TYPES = 4;
        public static final float LIGHTNING_DAMAGE=12f, SLOW_SECONDS=4f, SLOW_FACTOR=.50f;
        public static final float RADIUS = 24f, LIFETIME = 6f;
        public static final float HEAL = 18f, SHIELD_HP = 18f, SHIELD_SECONDS = 8f;
        public static final float SHIELD_MITIGATION = .55f;
        public static final float MIN_ROBOT_DISTANCE = 240f;
        public float x, y, life;
        public int type;
        final float[] noticeDelay=new float[MAX_PLAYERS];
        final boolean[] noticed=new boolean[MAX_PLAYERS];
        public Powerup() {}
        public Powerup(int type, float x, float y, float life) {
            this.type = type; this.x = x; this.y = y; this.life = life;
        }
    }
    public boolean powerupsEnabled = true;
    /** Opção da sala/treino, desligada por padrão. Só o host a decide. */
    public boolean comboEnabled = false;
    public final List<Powerup> powerups = new ArrayList<>();
    private float powerupWait;

    public static final int MAX_OBSTACLES = 3;
    public static class Obstacle {
        public static final int HORIZONTAL = 0, VERTICAL = 1, SPIKES = 2, FIRE = 3;
        public static final float HALF_LENGTH = 78, WALL_RADIUS = 34, SPIKE_RADIUS = 70, PAD_RADIUS = 76;
        public static final float DELAY = 0.85f, COOLDOWN = 2.5f, FLASH = 0.45f;
        public final int type;
        public final float x, y;
        // Placa livre em zero, contagem positiva e recarga negativa.
        public float timer;
        public Obstacle(int type, float x, float y) {
            this.type = type; this.x = x; this.y = y;
        }
        boolean occupiedBy(Robot r) {
            return r != null && r.alive && Math.hypot(r.x - x, r.y - y) <= PAD_RADIUS;
        }
        // Distância ao eixo do muro arredondado ou ao centro do motor.
        float offset(float delta, int axis) {
            return type == axis ? delta - Math.max(-HALF_LENGTH, Math.min(HALF_LENGTH, delta)) : delta;
        }
        float radius() { return type == SPIKES ? SPIKE_RADIUS : WALL_RADIUS; }
    }

    public boolean obstaclesEnabled, startedReady;
    public boolean fillBots = false;
    public int bestOf = 3;
    public static int normalizeBestOf(int n){return n==5?5:3;}
    public int requiredWins(){return normalizeBestOf(bestOf)/2+1;}
    public boolean canStartMatch(){return training || connectedHumans()>=2;}
    public boolean rankedMatch; // pelo menos dois humanos conectados na largada
    public final List<Obstacle> obstacles = new ArrayList<>();
    public static class Event {
        public int code, slot; public float x, y, amount;
        public Event(int c, float x, float y, float a, int s) { code = c; this.x = x; this.y = y; amount = a; slot = s; }
    }

    public final Player[] players = new Player[MAX_PLAYERS];
    public final Robot[] robots = new Robot[MAX_PLAYERS];
    public final List<Projectile> projectiles = new ArrayList<>();
    public final List<Mine> mines = new ArrayList<>();
    public final List<Event> events = new ArrayList<>();
    public int phase = PH_LOBBY;
    public int round = 0;
    public float phaseTimer = 0f;
    public int roundWinner = -1;   // -1 empate/nenhum
    public int champion = -1;
    public boolean training = false;
    /** A dificuldade só altera a tomada de decisão da IA no treino.
     *  MÉDIO preserva exatamente os parâmetros da versão 1.8. */
    public enum BotDifficulty {
        EASY("FÁCIL", .55f, .35f, 260f, .12f, .35f, .28f, .72f),
        MEDIUM("MÉDIO", .25f, .3f, 130f, .35f, .75f, .6f, 1f),
        HARD("DIFÍCIL", .055f, .065f, 16f, .40f, 1f, .98f, 1f);

        public final String label;
        final float thinkMin, thinkVariation, aimError, prediction, power1Chance, power2Chance, movement;
        BotDifficulty(String label, float thinkMin, float thinkVariation, float aimError,
                      float prediction, float power1Chance, float power2Chance, float movement) {
            this.label = label; this.thinkMin = thinkMin; this.thinkVariation = thinkVariation;
            this.aimError = aimError; this.prediction = prediction;
            this.power1Chance = power1Chance; this.power2Chance = power2Chance;
            this.movement = movement;
        }
    }
    public BotDifficulty botDifficulty = BotDifficulty.MEDIUM;
    /** ID único da partida LAN atual (gerado pelo host ao iniciar; revanche
     *  gera outro). Vazio fora de partida multiplayer. Serve para a
     *  pontuação somar uma única vez por partida. */
    public String matchId = "";
    private final Random rnd = new Random();
    private final float[][] pairHitCd = new float[MAX_PLAYERS][MAX_PLAYERS];
    private int lastCountShown = 99;
    private int lastPrepCountShown = 99;

    public Game() {
        for (int i = 0; i < MAX_PLAYERS; i++) { players[i] = null; robots[i] = null; }
    }

    public int playerCount() {
        int n = 0; for (Player p : players) if (p != null) n++; return n;
    }

    public int humanPlayerCount() {
        int n=0; for(Player p:players) if(p!=null&&!p.ai) n++; return n;
    }

    /** As vagas ficam abertas no lobby. Só na largada o host cria os bots;
     * eles não têm identidade de instalação nem reservam lugar na revanche. */
    private void fillFreeSlots() {
        if(training || !fillBots) return;
        String[] names={"FÚRIA","TITÂNIO","VOLTAGEM"};
        boolean[] types=new boolean[4];
        for(Player p:players) if(p!=null) types[p.type]=true;
        for(int slot=1;slot<MAX_PLAYERS;slot++) if(players[slot]==null){
            int type=((players[0]==null?0:players[0].type)+slot)%4;
            for(int n=0;n<4&&types[type];n++) type=(type+1)%4;
            types[type]=true;
            Player bot=new Player(slot);
            bot.name=names[slot-1]; bot.type=type; bot.ai=true; bot.ready=true;
            players[slot]=bot;
        }
    }

    public void clearFillBots() {
        if(training) return;
        for(int slot=1;slot<MAX_PLAYERS;slot++) if(players[slot]!=null&&players[slot].ai){
            players[slot]=null;robots[slot]=null;
        }
    }

    public int freeSlot() {
        for (int i = 0; i < MAX_PLAYERS; i++) if (players[i] == null) return i;
        return -1;
    }

    public Player addPlayer(String name, int type, boolean ai) {
        int s = freeSlot(); if (s < 0) return null;
        Player p = new Player(s); p.name = sanitize(name); p.type = clampType(type); p.ai = ai;
        p.ready = ai; players[s] = p; return p;
    }

    public static String sanitize(String n) {
        if (n == null) return "Jogador";
        n = n.replaceAll("[|;,\\n\\r]", " ").trim();
        if (n.isEmpty()) n = "Jogador";
        return n.length() > 14 ? n.substring(0, 14) : n;
    }

    public static int clampType(int t) { return Math.max(0, Math.min(3, t)); }

    /** O líder isolado com duas vitórias já é campeão, inclusive por 2 a 0.
     *  Retorna o slot do campeão ou -1 se é preciso jogar outro round. */
    public static int championOf(int[] wins, int roundsPlayed) {
        return championOf(wins,roundsPlayed,3);
    }
    public static int championOf(int[] wins,int roundsPlayed,int bestOf) {
        int required=normalizeBestOf(bestOf)/2+1;
        if (roundsPlayed < required) return -1;
        int best = -1, bestWins = -1; boolean tie = false;
        for (int i = 0; i < wins.length; i++) {
            if (wins[i] > bestWins) { bestWins = wins[i]; best = i; tie = false; }
            else if (wins[i] == bestWins && wins[i] > 0) tie = true;
        }
        if (tie || bestWins < required) return -1;
        return best;
    }

    public boolean startMatch() {
        if(!canStartMatch())return false;
        bestOf=normalizeBestOf(bestOf);
        rankedMatch = !training && connectedHumans()>=2;
        fillFreeSlots();
        startedReady = !training && allHumansReady();
        for (Player p : players) if (p != null) p.wins = 0;
        round = 0; champion = -1;
        startRound();
        return true;
    }

    // ---------------- preparação de 15 s (v1.6, só multiplayer) ----------------
    /** INICIAR confirma o host e preserva os aceites dos convidados. */
    public void startPreparation() {
        phase = PH_PREP;
        rankedMatch = false;
        phaseTimer = PREP_SECONDS;
        lastPrepCountShown = 99;
        round = 0; champion = -1; roundWinner = -1;
        matchId = "";
        projectiles.clear(); mines.clear(); events.clear(); obstacles.clear(); powerups.clear(); powerupWait = 0;
        for (int i = 0; i < MAX_PLAYERS; i++) {
            robots[i] = null;
            if (players[i] != null) {
                players[i].wins = 0;
                if (i == 0) players[i].ready = true;
            }
        }
    }

    /** Host cancelou a preparação: volta ao lobby normal, sem partida.
     *  Host (slot 0) volta a constar pronto, como no lobby de sempre;
     *  os convidados desmarcam e tocam PRONTO de novo quando quiserem. */
    public void cancelPreparation() {
        phase = PH_LOBBY;
        phaseTimer = 0f;
        matchId = "";
        for (Player p : players)
            if (p != null) p.ready = p.ai || p.slot == 0;
    }

    /** Troca o robô de um jogador. Durante a preparação, trocar desmarca
     *  o pronto: precisa aceitar de novo com o robô novo. */
    public void chooseType(int slot, int type) {
        if (slot < 0 || slot >= MAX_PLAYERS || players[slot] == null) return;
        players[slot].type = clampType(type);
        if (phase == PH_PREP) players[slot].ready = false;
    }

    public int connectedHumans() {
        int n = 0;
        for (Player p : players) if (p != null && !p.ai && p.connected) n++;
        return n;
    }

    /** Todos os humanos conectados aceitaram? (Desconectado não segura a
     *  partida: ele entra forçado ao reconectar/receber o estado.) */
    public boolean allHumansReady() {
        boolean any = false;
        for (Player p : players) {
            if (p == null || p.ai || !p.connected) continue;
            any = true;
            if (!p.ready) return false;
        }
        return any;
    }

    /** Avança o relógio da preparação (só o host chama; o cliente só
     *  exibe o tempo transmitido). Retorna PREP_COMECA quando todos
     *  aceitaram ou o tempo acabou (quem não aceitou entra forçado com
     *  o robô selecionado), PREP_CANCELA se sobrou menos de 2 humanos
     *  conectados, senão PREP_CONTINUA. */
    public int updatePreparation(float dt) {
        if (phase != PH_PREP) return PREP_CONTINUA;
        if (!(dt > 0f)) dt = 0f;
        if (dt > 0.1f) dt = 0.1f;
        phaseTimer -= dt;
        int shown = (int) Math.ceil(phaseTimer);
        if (shown != lastPrepCountShown && shown >= 1 && shown <= 3) {
            lastPrepCountShown = shown;
            emit(EV_COUNT, 0, 0, shown, -1); // bip nos últimos 3 s
        }
        boolean todosProntos = allHumansReady();
        if (!todosProntos && phaseTimer > 0f) return PREP_CONTINUA;
        // sobrou menos de 2 conectados: espera o relógio (o convidado
        // pode reconectar); só cancela quando o tempo acabar
        if (connectedHumans() < 2)
            return phaseTimer > 0f ? PREP_CONTINUA : PREP_CANCELA;
        return PREP_COMECA;
    }

    public void startRound() {
        round++;
        projectiles.clear(); mines.clear(); powerups.clear();
        powerupWait = powerupsEnabled ? randomPowerupWait() : 0;
        float[][] spawns = {{220, 220}, {ARENA_W - 220, 220}, {220, ARENA_H - 220}, {ARENA_W - 220, ARENA_H - 220}};
        for (int i = 0; i < MAX_PLAYERS; i++) {
            if (players[i] == null) { robots[i] = null; continue; }
            Robot r = new Robot();
            r.slot = i; r.type = players[i].type;
            r.x = r.rx = spawns[i][0]; r.y = r.ry = spawns[i][1];
            r.angle = r.rangle = (float) Math.atan2(ARENA_H / 2 - r.y, ARENA_W / 2 - r.x);
            r.maxHp = r.hp = TYPE_HP[r.type]*(players[i].ai?2f:1f);
            r.alive = true;
            robots[i] = r;
        }
        obstacles.clear();
        if (obstaclesEnabled) {
            // Três faixas longe das largadas. Mesmo dois muros alinhados
            // deixam passagem para um robô entre as extremidades.
            int[] lanes = {0, 1, 2};
            int count = 1 + rnd.nextInt(MAX_OBSTACLES);
            for (int i = 0; i < count; i++) {
                int index = i + rnd.nextInt(lanes.length - i);
                int lane = lanes[index];
                lanes[index] = lanes[i];
                int type;
                switch (rnd.nextInt(3)) {
                    case 0: type = rnd.nextBoolean() ? Obstacle.HORIZONTAL : Obstacle.VERTICAL; break;
                    case 1: type = Obstacle.SPIKES; break;
                    default: type = Obstacle.FIRE;
                }
                obstacles.add(new Obstacle(type, 430 + 355 * lane + rnd.nextInt(31),
                    275 + rnd.nextInt(451)));
            }
        }
        phase = PH_COUNTDOWN; phaseTimer = 3.6f; lastCountShown = 99; roundWinner = -1;
    }

    public void setInput(int slot, float jx, float jy, boolean p1, boolean p2) {
        setInput(slot,jx,jy,p1,p2,false);
    }
    public void setInput(int slot, float jx, float jy, boolean p1, boolean p2, boolean p3) {
        setInput(slot,jx,jy,p1,p2,p3,false);
    }
    public void setInput(int slot, float jx, float jy, boolean p1, boolean p2, boolean p3, boolean p4) {
        if (slot < 0 || slot >= MAX_PLAYERS || robots[slot] == null) return;
        Robot r = robots[slot];
        if (Float.isNaN(jx) || Float.isInfinite(jx)) jx = 0;
        if (Float.isNaN(jy) || Float.isInfinite(jy)) jy = 0;
        float m = (float) Math.hypot(jx, jy);
        if (m > 1f) { jx /= m; jy /= m; }
        r.jx = jx; r.jy = jy;
        // O direcional pode ser preparado durante a contagem; poderes não
        // ficam enfileirados para disparar automaticamente na largada.
        if (phase == PH_FIGHT) {
            if (p1) r.wantP1 = true;
            if (p2) r.wantP2 = true;
            if (p3) r.wantP3 = true;
            if (p4 && comboEnabled) r.wantP4 = true;
        }
        if (!comboEnabled) r.wantP4 = false;
    }

    private void emit(int code, float x, float y, float amount, int slot) {
        if (events.size() < 60) events.add(new Event(code, x, y, amount, slot));
    }

    public void update(float dt) {
        if (!(dt > 0f)) return;
        if (dt > 0.1f) dt = 0.1f;
        if (phase == PH_COUNTDOWN) {
            phaseTimer -= dt;
            int shown = (int) Math.ceil(phaseTimer - 0.6f);
            if (shown != lastCountShown && shown >= 1 && shown <= 3) {
                lastCountShown = shown; emit(EV_COUNT, 0, 0, shown, -1);
            }
            if (phaseTimer <= 0.6f && lastCountShown != 0) { lastCountShown = 0; emit(EV_GO, 0, 0, 0, -1); }
            if (phaseTimer <= 0f) { phase = PH_FIGHT; }
            return;
        }
        if (phase == PH_ROUND_END) {
            updateProjectiles(dt); updateRobots(dt, false);
            for (Robot r : robots) if (r != null && r.hammerAge >= 0) {
                r.hammerAge += dt; if (r.hammerAge >= HAMMER_DURATION) r.hammerAge = -1;
            }
            phaseTimer -= dt;
            if (phaseTimer <= 0f) {
                int[] wins = new int[MAX_PLAYERS];
                for (int i = 0; i < MAX_PLAYERS; i++) wins[i] = players[i] == null ? 0 : players[i].wins;
                champion = championOf(wins, round, bestOf);
                if (champion >= 0) {
                    phase = PH_MATCH_END; phaseTimer = 0f;
                    emit(EV_VICTORY, 0, 0, 0, champion);
                } else startRound();
            }
            return;
        }
        if (phase != PH_FIGHT) return;

        for (int i = 0; i < MAX_PLAYERS; i++)
            for (int j = 0; j < MAX_PLAYERS; j++)
                if (pairHitCd[i][j] > 0) pairHitCd[i][j] -= dt;

        for (Robot r : robots) {
            if (r == null || !r.alive) continue;
            Player p = players[r.slot];
            if (p != null && p.ai) aiControl(r, dt);
            if (p != null && !p.connected && !p.ai) { r.jx = 0; r.jy = 0; }
            if (r.cd1 > 0) r.cd1 -= dt;
            if (r.cd2 > 0) r.cd2 -= dt;
            if (r.cd3 > 0) r.cd3 = Math.max(0,r.cd3-dt);
            if (!comboEnabled) { r.cd4 = 0; r.wantP4 = false; }
            else if (r.cd4 > 0) r.cd4 = Math.max(0,r.cd4-dt);
            if (r.sawTime > 0) r.sawTime -= dt;
            if (r.shieldTime > 0) r.shieldTime -= dt;
            if (r.pickupShieldTime > 0) {
                r.pickupShieldTime = Math.max(0, r.pickupShieldTime - dt);
                if (r.pickupShieldTime == 0) r.pickupShield = 0;
            }
            if (r.stunTime > 0) r.stunTime -= dt;
            if(r.slowTime>0)r.slowTime=Math.max(0,r.slowTime-dt);
            if (r.hitFlash > 0) r.hitFlash -= dt;
            if (r.wantP4) { r.wantP4 = false; if (useCombo(r)) r.wantP1=r.wantP2=r.wantP3=false; }
            if (r.wantP1) { r.wantP1 = false; usePower(r, 1); }
            if (r.wantP2) { r.wantP2 = false; usePower(r, 2); }
            if (r.wantP3) { r.wantP3 = false; useSuper(r); }
        }
        updateRobots(dt, true);
        collideRobots();
        for (Obstacle o : obstacles) {
            if (o.type == Obstacle.FIRE) updateFire(o, dt);
            else for (Robot r : robots) {
                if (r == null || !r.alive) continue;
                collideObstacle(o, r);
                r.rx = r.x; r.ry = r.y;
            }
        }
        updateHammers(dt);
        sawDamage(dt);
        updateProjectiles(dt);
        updateMines(dt);

        int alive = 0, lastAlive = -1;
        for (Robot r : robots) if (r != null && r.alive) { alive++; lastAlive = r.slot; }
        if (alive > 1) {
            updatePowerups(dt);
            // O raio pode eliminar adversários no mesmo frame.
            alive=0;lastAlive=-1;
            for(Robot r:robots)if(r!=null&&r.alive){alive++;lastAlive=r.slot;}
        }
        if (alive <= 1 && playerCount() >= 2) {
            powerups.clear();
            for (Robot r : robots) if (r != null) r.pickupShield = r.pickupShieldTime = r.slowTime = 0;
            roundWinner = alive == 1 ? lastAlive : -1;
            if (roundWinner >= 0 && players[roundWinner] != null) players[roundWinner].wins++;
            phase = PH_ROUND_END; phaseTimer = 4.2f;
        }
    }

    /** Pausa entre oportunidades, medida apenas durante o combate. */
    private float randomPowerupWait() { return 5f + rnd.nextFloat() * 5f; }

    /** Procura o ponto que maximiza a distância ao robô vivo MAIS próximo.
     *  Uma malha densa evita favorecer qualquer slot; candidatos perigosos,
     *  inacessíveis junto às paredes ou colados em obstáculos são rejeitados.
     *  Não há trabalho por quadro de busca de posição, somente ao gerar item. */
    private Powerup spawnPowerup() {
        float margin = WALL + 46f + Powerup.RADIUS + 6f;
        final int cols = 38, rows = 22;
        float best = Powerup.MIN_ROBOT_DISTANCE, bestX = 0, bestY = 0;
        // Percurso com origem aleatória resolve empates simétricos sem viés de lado.
        int start = rnd.nextInt(cols * rows);
        for (int k = 0; k < cols * rows; k++) {
            int i = (start + k) % (cols * rows);
            float x = margin + (ARENA_W - 2*margin) * (i % cols) / (cols - 1);
            float y = margin + (ARENA_H - 2*margin) * (i / cols) / (rows - 1);
            float nearest = Float.POSITIVE_INFINITY;
            for (Robot r : robots)
                if (r != null && r.alive)
                    nearest = Math.min(nearest, (float)Math.hypot(x-r.x, y-r.y));
            if (nearest <= best || !powerupPositionClear(x, y)) continue;
            best = nearest; bestX = x; bestY = y;
        }
        if (best <= Powerup.MIN_ROBOT_DISTANCE) return null;
        Powerup item=new Powerup(rnd.nextInt(Powerup.TYPES),bestX,bestY,Powerup.LIFETIME);
        for(int i=0;i<MAX_PLAYERS;i++)if(players[i]!=null&&players[i].ai)
            item.noticeDelay[i]=rnd.nextFloat()*2f;
        return item;
    }

    private boolean powerupPositionClear(float x, float y) {
        for (Obstacle o : obstacles) {
            float dx = o.offset(x-o.x, Obstacle.HORIZONTAL);
            float dy = o.offset(y-o.y, Obstacle.VERTICAL);
            float radius = o.type == Obstacle.FIRE ? Obstacle.PAD_RADIUS : o.radius();
            if (Math.hypot(dx,dy) < radius + 46 + Powerup.RADIUS + 8) return false;
        }
        for (Mine m : mines)
            if (Math.hypot(x-m.x,y-m.y) < 110f) return false;
        return true;
    }

    private void updatePowerups(float dt) {
        if (!powerupsEnabled) {
            powerups.clear();
            return;
        }
        // Um item por vez. Se ninguém alcançar em seis segundos, a oportunidade some.
        if (powerups.isEmpty()) {
            powerupWait -= dt;
            if (powerupWait <= 0) {
                Powerup p = spawnPowerup();
                if (p != null) powerups.add(p);
                else powerupWait = randomPowerupWait();
            }
            return;
        }
        for (int i = powerups.size() - 1; i >= 0; i--) {
            Powerup p = powerups.get(i);
            p.life -= dt;
            if (p.life <= 0) {
                powerups.remove(i);
                continue;
            }
            Robot nearest = null;
            float best = Float.POSITIVE_INFINITY;
            for (Robot r : robots) {
                if (r == null || !r.alive) continue;
                float d = (float)Math.hypot(r.x-p.x,r.y-p.y);
                if (d <= r.radius() + Powerup.RADIUS && d < best) {
                    nearest = r; best = d;
                }
            }
            if (nearest == null) continue;
            if (p.type == Powerup.HEALTH) {
                float before = nearest.hp;
                nearest.hp = Math.min(nearest.maxHp, nearest.hp + Powerup.HEAL);
                emit(EV_PICKUP_HEALTH, p.x, p.y, nearest.hp-before, nearest.slot);
            } else if(p.type==Powerup.SHIELD) {
                // Renova o escudo, sem acumular reservas ilimitadas.
                nearest.pickupShield = Powerup.SHIELD_HP;
                nearest.pickupShieldTime = Powerup.SHIELD_SECONDS;
                emit(EV_PICKUP_SHIELD, p.x, p.y, Powerup.SHIELD_HP, nearest.slot);
            } else if(p.type==Powerup.LIGHTNING) {
                emit(EV_PICKUP_LIGHTNING,p.x,p.y,0,nearest.slot);
                for(Robot other:robots)if(other!=null&&other.alive&&other!=nearest){
                    float before=other.hp;
                    emit(EV_LIGHTNING_STRIKE,other.x,other.y,0,other.slot);
                    damage(other,Powerup.LIGHTNING_DAMAGE,nearest.slot);
                    if(before>other.hp)emit(EV_DAMAGE,other.x,other.y-50,before-other.hp,other.slot);
                }
            } else if(p.type==Powerup.SLOW) {
                emit(EV_PICKUP_SLOW,p.x,p.y,Powerup.SLOW_SECONDS,nearest.slot);
                for(Robot other:robots)if(other!=null&&other.alive&&other!=nearest){
                    if(other.slowTime<=0){other.vx*=Powerup.SLOW_FACTOR;other.vy*=Powerup.SLOW_FACTOR;}
                    other.slowTime=Powerup.SLOW_SECONDS;
                }
            }
            powerups.remove(i);
        }
        if (powerups.isEmpty()) powerupWait = randomPowerupWait();
    }

    /** Compensação exclusivamente visual para o convidado da LAN.
     * O host continua decidindo posições reais, colisões, HP e poderes.
     * A própria figura mantém velocidade visual entre snapshots, em vez de
     * voltar a arrancar do zero toda vez que chega um pacote anterior ao input.
     * O servidor corrige a previsão; distância à posição real é limitada. */
    public void updateClientVisualPose(float dt,int stateAgeMs,int latencyMs,
                                       int localSlot,float localX,float localY) {
        updateClientVisualPose(dt,stateAgeMs,latencyMs,-1,localSlot,localX,localY);
    }
    public void updateClientVisualPose(float dt,int stateAgeMs,int latencyMs,int hostDelayMs,
                                       int localSlot,float localX,float localY) {
        if(!(dt>0) || !Float.isFinite(dt))return;
        dt=Math.min(.05f,dt);
        // RTT/2 é uma aproximação (a LAN pode ser assimétrica).
        float age=stateAgeMs<0?0:Math.min(120,stateAgeMs)*.001f;
        float half=latencyMs<0?.012f:Math.min(80,Math.max(0,latencyMs)*.5f)*.001f;
        float wait=hostDelayMs<0?0:Math.min(60,hostDelayMs)*.001f;
        if(!Float.isFinite(localX))localX=0;
        if(!Float.isFinite(localY))localY=0;
        float inputMag=(float)Math.hypot(localX,localY);
        if(inputMag>1){localX/=inputMag;localY/=inputMag;inputMag=1;}
        for(Robot r:robots){
            if(r==null)continue;
            if(r.hitFlash>0)r.hitFlash=Math.max(0,r.hitFlash-dt);
            if(phase!=PH_FIGHT||!r.alive||stateAgeMs<0){
                r.rx=r.x;r.ry=r.y;r.rangle=r.angle;
                r.visualVelocityValid=false;r.resetVisualPrediction=false;
                continue;
            }
            boolean own=r.slot==localSlot;
            boolean canSteer=own&&stateAgeMs<250&&r.stunTime<=0&&(r.hammerAge<0||r.hammerAge>=HAMMER_IMPACT);
            float horizon=own?Math.min(.16f,age+half+wait+.028f):Math.min(.12f,age+half+.018f);
            float slow=r.slowTime>0?Powerup.SLOW_FACTOR:1f;
            float px=r.x,py=r.y,vx=r.vx,vy=r.vy,targetAngle=r.angle,cruise=TYPE_SPEED[r.type]*slow;
            if(canSteer){
                // Projeção curta da amostra autoritativa com a direção atual.
                float remaining=horizon;
                while(remaining>0.0001f){
                    float step=Math.min(1f/60f,remaining);remaining-=step;
                    if(inputMag>.12f){vx+=localX*1500f*slow*step;vy+=localY*1500f*slow*step;}
                    float damp=(float)Math.exp(-2.1f*step);
                    vx*=damp;vy*=damp;
                    float speed=(float)Math.hypot(vx,vy);
                    if(speed>cruise){
                        float targetSpeed=cruise+(speed-cruise)*(float)Math.exp(-1.6f*step);
                        targetSpeed=Math.min(cruise*1.55f,targetSpeed);
                        vx*=targetSpeed/speed;vy*=targetSpeed/speed;
                    }
                    px+=vx*step;py+=vy*step;
                }
                if(inputMag>.12f)targetAngle=(float)Math.atan2(localY,localX);
            } else {
                px+=vx*horizon;py+=vy*horizon;
            }
            float maxOffset=65f, dx=px-r.x, dy=py-r.y;
            float displacement=(float)Math.hypot(dx,dy);
            if(displacement>maxOffset){px=r.x+dx*maxOffset/displacement;py=r.y+dy*maxOffset/displacement;}
            float rad=r.radius();
            px=Math.max(WALL+rad,Math.min(ARENA_W-WALL-rad,px));
            py=Math.max(WALL+rad,Math.min(ARENA_H-WALL-rad,py));
            boolean projectedBlocked=visualBlocked(r,px,py);
            if(projectedBlocked){px=r.x;py=r.y;}
            float error=(float)Math.hypot(r.rx-r.x,r.ry-r.y);
            if(error>160f||r.resetVisualPrediction){
                r.rx=r.x;r.ry=r.y;r.rangle=r.angle;
                r.visualVelocityValid=false;r.resetVisualPrediction=false;
            }
            if(canSteer&&!projectedBlocked){
                // Client-side prediction leve: integra só a representação
                // visual por frame, não recria dano, ataque, obstáculos ou IA.
                if(!r.visualVelocityValid){r.visualVx=r.vx;r.visualVy=r.vy;r.visualVelocityValid=true;}
                if(inputMag>.12f){r.visualVx+=localX*1500f*slow*dt;r.visualVy+=localY*1500f*slow*dt;}
                float damp=(float)Math.exp(-2.1f*dt);r.visualVx*=damp;r.visualVy*=damp;
                float speed=(float)Math.hypot(r.visualVx,r.visualVy);
                if(speed>cruise){
                    float targetSpeed=Math.min(cruise*1.55f,cruise+(speed-cruise)*(float)Math.exp(-1.6f*dt));
                    r.visualVx*=targetSpeed/speed;r.visualVy*=targetSpeed/speed;
                }
                // Corrige também a velocidade visual para acompanhar um
                // impulso legítimo (turbo, pancada ou atrito) recebido do host.
                float vf=1f-(float)Math.exp(-6f*dt);
                r.visualVx+=(vx-r.visualVx)*vf;r.visualVy+=(vy-r.visualVy)*vf;
                float nx=r.rx+r.visualVx*dt,ny=r.ry+r.visualVy*dt;
                float reconcile=1f-(float)Math.exp(-11f*dt);
                nx+=(px-nx)*reconcile;ny+=(py-ny)*reconcile;
                dx=nx-r.x;dy=ny-r.y;displacement=(float)Math.hypot(dx,dy);
                if(displacement>maxOffset){nx=r.x+dx*maxOffset/displacement;ny=r.y+dy*maxOffset/displacement;}
                nx=Math.max(WALL+rad,Math.min(ARENA_W-WALL-rad,nx));
                ny=Math.max(WALL+rad,Math.min(ARENA_H-WALL-rad,ny));
                if(visualBlocked(r,nx,ny)){
                    r.rx=px;r.ry=py;r.visualVelocityValid=false;
                }else{r.rx=nx;r.ry=ny;}
            }else{
                r.visualVelocityValid=false;
                float blend=1f-(float)Math.exp(-(own?36f:25f)*dt);
                r.rx+=(px-r.rx)*blend;r.ry+=(py-r.ry)*blend;
            }
            // Correção final limitada inclusive quando o snapshot corrige
            // rapidamente a posição central em sentido oposto.
            dx=r.rx-r.x;dy=r.ry-r.y;displacement=(float)Math.hypot(dx,dy);
            if(displacement>maxOffset){r.rx=r.x+dx*maxOffset/displacement;r.ry=r.y+dy*maxOffset/displacement;}
            r.rx=Math.max(WALL+rad,Math.min(ARENA_W-WALL-rad,r.rx));
            r.ry=Math.max(WALL+rad,Math.min(ARENA_H-WALL-rad,r.ry));
            r.rangle=turnToward(r.rangle,targetAngle,(canSteer&&inputMag>.12f?10f:22f)*dt);
        }
    }
    private boolean visualBlocked(Robot r,float px,float py){
        for(Robot other:robots){
            if(other==null||!other.alive||other==r)continue;
            float min=r.radius()+other.radius();
            float now=(float)Math.hypot(r.x-other.x,r.y-other.y);
            float next=(float)Math.hypot(px-other.x,py-other.y);
            if(next<min&&next<now)return true;
        }
        for(Obstacle o:obstacles){
            if(o.type==Obstacle.FIRE)continue;
            float now=(float)Math.hypot(o.offset(r.x-o.x,Obstacle.HORIZONTAL),o.offset(r.y-o.y,Obstacle.VERTICAL));
            float next=(float)Math.hypot(o.offset(px-o.x,Obstacle.HORIZONTAL),o.offset(py-o.y,Obstacle.VERTICAL));
            if(next<o.radius()+r.radius()&&next<now)return true;
        }
        return false;
    }

    private void updateRobots(float dt, boolean control) {
        for (Robot r : robots) {
            if (r == null || !r.alive) continue;
            float slow=r.slowTime>0?Powerup.SLOW_FACTOR:1f;
            if (control && r.stunTime <= 0 && (r.hammerAge < 0 || r.hammerAge >= HAMMER_IMPACT)) {
                float mag = (float) Math.hypot(r.jx, r.jy);
                if (mag > 0.12f) {
                    float target = (float) Math.atan2(r.jy, r.jx);
                    r.angle = turnToward(r.angle, target, 7.5f * dt);
                    float accel = 1500f*slow;
                    r.vx += r.jx * accel * dt;
                    r.vy += r.jy * accel * dt;
                }
            }
            float damp = (float) Math.exp(-2.1f * dt);
            r.vx *= damp; r.vy *= damp;
            float maxV = TYPE_SPEED[r.type] * slow * 1.55f; // permite impulso de turbo/colisao
            float sp = (float) Math.hypot(r.vx, r.vy);
            float cruise = TYPE_SPEED[r.type]*slow;
            if (sp > cruise && control) { // atrito extra acima da velocidade de cruzeiro
                float f = (float) Math.exp(-1.6f * dt);
                float ns = cruise + (sp - cruise) * f;
                r.vx *= ns / sp; r.vy *= ns / sp; sp = ns;
            }
            if (sp > maxV) { r.vx *= maxV / sp; r.vy *= maxV / sp; }
            r.x += r.vx * dt; r.y += r.vy * dt;
            float rad = r.radius();
            if (r.x < WALL + rad) { r.x = WALL + rad; if (r.vx < 0) { wallHit(r, -r.vx); r.vx = -r.vx * 0.45f; } }
            if (r.x > ARENA_W - WALL - rad) { r.x = ARENA_W - WALL - rad; if (r.vx > 0) { wallHit(r, r.vx); r.vx = -r.vx * 0.45f; } }
            if (r.y < WALL + rad) { r.y = WALL + rad; if (r.vy < 0) { wallHit(r, -r.vy); r.vy = -r.vy * 0.45f; } }
            if (r.y > ARENA_H - WALL - rad) { r.y = ARENA_H - WALL - rad; if (r.vy > 0) { wallHit(r, r.vy); r.vy = -r.vy * 0.45f; } }
            r.rx = r.x; r.ry = r.y; r.rangle = r.angle;
        }
    }

    private void updateFire(Obstacle o, float dt) {
        if (o.timer < 0) {
            o.timer = Math.min(0, o.timer + dt);
        } else if (o.timer == 0) {
            for (Robot r : robots) if (o.occupiedBy(r)) {
                o.timer = Obstacle.DELAY;
                break;
            }
        } else if ((o.timer -= dt) <= 0) {
            o.timer = -Obstacle.COOLDOWN;
            for (Robot r : robots) if (o.occupiedBy(r)) hazardHit(r, 22);
        }
    }

    private void hazardHit(Robot r, float amount) {
        float before = r.hp;
        damage(r, amount, -1);
        emit(EV_HIT, r.x, r.y, amount, r.slot);
        emit(EV_DAMAGE, r.x, r.y - 50, before - r.hp, r.slot);
    }

    private void collideObstacle(Obstacle o, Robot r) {
        float dx = o.offset(r.x - o.x, Obstacle.HORIZONTAL);
        float dy = o.offset(r.y - o.y, Obstacle.VERTICAL);
        float d = (float) Math.hypot(dx, dy);
        float limit = r.radius() + o.radius();
        if (d >= limit) return;
        if (d == 0) {
            if (o.type == Obstacle.HORIZONTAL) dy = 1;
            else dx = 1;
        }
        float nx = d == 0 ? dx : dx / d, ny = d == 0 ? dy : dy / d;
        r.x += nx * (limit - d);
        r.y += ny * (limit - d);
        float impact = -(nx * r.vx + ny * r.vy);
        if (impact <= 0) return;
        float impulse = impact * 1.45f;
        if (o.type == Obstacle.SPIKES) {
            hazardHit(r, 12);
            impulse = impact + 480;
        } else wallHit(r, impact);
        r.vx += nx * impulse;
        r.vy += ny * impulse;
    }

    private void wallHit(Robot r, float impact) {
        if (impact > 430f) {
            float dmg = (impact - 430f) * 0.035f;
            damage(r, dmg, -1);
            emit(EV_HIT, r.x, r.y, dmg, r.slot);
        }
    }

    private void collideRobots() {
        for (int i = 0; i < MAX_PLAYERS; i++) {
            Robot a = robots[i]; if (a == null || !a.alive) continue;
            for (int j = i + 1; j < MAX_PLAYERS; j++) {
                Robot b = robots[j]; if (b == null || !b.alive) continue;
                float dx = b.x - a.x, dy = b.y - a.y;
                float dist = (float) Math.hypot(dx, dy);
                float min = a.radius() + b.radius();
                if (dist >= min || dist < 0.01f) continue;
                float nx = dx / dist, ny = dy / dist;
                float overlap = (min - dist) / 2f;
                float ma = TYPE_MASS[a.type], mb = TYPE_MASS[b.type];
                a.x -= nx * overlap * (mb / (ma + mb)) * 2f * 0.5f;
                a.y -= ny * overlap * (mb / (ma + mb)) * 2f * 0.5f;
                b.x += nx * overlap * (ma / (ma + mb)) * 2f * 0.5f;
                b.y += ny * overlap * (ma / (ma + mb)) * 2f * 0.5f;
                float rvx = b.vx - a.vx, rvy = b.vy - a.vy;
                float rel = rvx * nx + rvy * ny; // negativo = aproximando
                if (rel < 0) {
                    float impulse = -(1.55f) * rel / (1f / ma + 1f / mb);
                    a.vx -= impulse / ma * nx; a.vy -= impulse / ma * ny;
                    b.vx += impulse / mb * nx; b.vy += impulse / mb * ny;
                    float impact = -rel;
                    if (impact > 150f && pairHitCd[i][j] <= 0) {
                        pairHitCd[i][j] = pairHitCd[j][i] = 0.35f;
                        float base = (impact - 150f) * 0.045f;
                        float dmgB = base * (ma / mb) * (a.sawTime > 0 ? 1.5f : 1f);
                        float dmgA = base * (mb / ma) * (b.sawTime > 0 ? 1.5f : 1f);
                        // quem bate mais rapido na direcao do outro causa mais dano
                        float aToward = Math.max(0, a.vx * nx + a.vy * ny);
                        float bToward = Math.max(0, -(b.vx * nx + b.vy * ny));
                        dmgB *= 0.5f + aToward / Math.max(1f, aToward + bToward);
                        dmgA *= 0.5f + bToward / Math.max(1f, aToward + bToward);
                        float shownB = damageShown(b, dmgB, i), shownA = damageShown(a, dmgA, j);
                        emit(EV_HIT, (a.x + b.x) / 2, (a.y + b.y) / 2, Math.max(dmgA, dmgB), -1);
                        if (shownB >= 3) emit(EV_DAMAGE, b.x, b.y - 50, shownB, j);
                        if (shownA >= 3) emit(EV_DAMAGE, a.x, a.y - 50, shownA, i);
                    }
                }
            }
        }
    }

    private void updateHammers(float dt) {
        for (Robot r : robots) {
            if (r == null || !r.alive || r.hammerAge < 0) continue;
            float before = r.hammerAge;
            if (before < HAMMER_IMPACT && r.stunTime > 0) {
                r.hammerAge = -1; r.comboWave=r.queuedHammer=r.queuedComboWave=false; continue;
            }
            r.hammerAge += dt;
            if (before < HAMMER_IMPACT && r.hammerAge >= HAMMER_IMPACT) {
                float dx = (float)Math.cos(r.angle), dy = (float)Math.sin(r.angle);
                float hx = r.x+dx*HAMMER_REACH, hy = r.y+dy*HAMMER_REACH;
                emit(EV_HAMMER,hx,hy,r.angle,r.slot);
                for (Robot o : robots) {
                    if (o == null || !o.alive || o == r) continue;
                    float forward=(o.x-r.x)*dx+(o.y-r.y)*dy;
                    if (forward < 48f || Math.hypot(o.x-hx,o.y-hy) > o.radius()+HAMMER_RADIUS) continue;
                    float hp = o.hp;
                    damage(o,HAMMER_DAMAGE,r.slot);
                    o.vx += dx*390f/TYPE_MASS[o.type]; o.vy += dy*390f/TYPE_MASS[o.type];
                    emit(EV_DAMAGE,o.x,o.y-50,hp-o.hp,o.slot);
                }
                if(r.comboWave) { r.comboWave=false; hammerWave(r); }
            }
            if (r.hammerAge >= HAMMER_DURATION) {
                r.hammerAge = -1;
                if (r.queuedHammer) {
                    boolean wave = r.queuedComboWave;
                    r.queuedHammer=r.queuedComboWave=false;
                    if (r.stunTime<=0) startHammer(r,wave);
                }
            }
        }
    }

    private void startHammer(Robot r, boolean wave) {
        if (r.hammerAge>=0) {
            // Não cancela a martelada em andamento quando o outro botão é usado.
            r.queuedHammer=true;
            r.queuedComboWave |= wave;
            return;
        }
        r.hammerAge=0;
        r.comboWave=wave;
        r.vx*=.42f; r.vy*=.42f;
    }

    private void sawDamage(float dt) {
        for (Robot r : robots) {
            if (r == null || !r.alive || r.sawTime <= 0) continue;
            float fx = r.x + (float) Math.cos(r.angle) * 78f;
            float fy = r.y + (float) Math.sin(r.angle) * 78f;
            for (Robot o : robots) {
                if (o == null || !o.alive || o == r) continue;
                if (Math.hypot(o.x - fx, o.y - fy) < o.radius() + 34f) {
                    float dmg = 26f * dt;
                    damage(o, dmg, r.slot);
                    o.vx += Math.cos(r.angle) * 260f * dt * 4f;
                    o.vy += Math.sin(r.angle) * 260f * dt * 4f;
                    if (rnd.nextFloat() < dt * 14f) emit(EV_HIT, fx, fy, 2, o.slot);
                }
            }
        }
    }

    public void damage(Robot r, float dmg, int fromSlot) {
        if (r == null || !r.alive || !(dmg > 0)) return;
        if (r.shieldTime > 0) dmg *= 0.35f;
        if (r.pickupShield > 0 && r.pickupShieldTime > 0) {
            float absorbed = Math.min(r.pickupShield, dmg * Powerup.SHIELD_MITIGATION);
            r.pickupShield = Math.max(0, r.pickupShield - absorbed);
            dmg -= absorbed;
            if (r.pickupShield == 0) r.pickupShieldTime = 0;
        }
        r.hp -= dmg; r.hitFlash = 0.12f;
        if (r.hp <= 0) {
            r.hp = 0; r.alive = false;
            r.pickupShield = r.pickupShieldTime = r.slowTime = 0;
            emit(EV_EXPLOSION, r.x, r.y, 0, r.slot);
        }
    }

    /** Preserva os números antigos sem power-ups; com escudo coletável, exibe
     *  exatamente a vida perdida, não o dano antes da absorção. */
    private float damageShown(Robot r, float dmg, int fromSlot) {
        boolean shield = r.pickupShield > 0 && r.pickupShieldTime > 0;
        float before = r.hp;
        damage(r,dmg,fromSlot);
        return shield ? before-r.hp : dmg;
    }

    private void usePower(Robot r, int which) {
        if (!r.alive || r.stunTime > 0 || phase != PH_FIGHT) return;
        if (which == 1 && r.cd1 > 0) return;
        if (which == 2 && r.cd2 > 0) return;
        switch (r.type) {
            case 0: // TRITURADOR
                if (which == 1) { r.cd1 = CD1[0]; r.sawTime = 2.6f; emit(EV_SAW, r.x, r.y, 0, r.slot); }
                else {
                    r.cd2 = CD2[0];
                    r.vx += Math.cos(r.angle) * 620f; r.vy += Math.sin(r.angle) * 620f;
                    emit(EV_TURBO, r.x, r.y, 0, r.slot);
                }
                break;
            case 1: // MARTELO
                if (which == 1) {
                    r.cd1 = CD1[1];
                    startHammer(r,false);
                } else {
                    r.cd2 = CD2[1]; hammerWave(r);
                }
                break;
            case 2: // LANCADOR
                if (which == 1) {
                    r.cd1 = CD1[2];
                    Projectile p = new Projectile();
                    p.x = r.x + (float) Math.cos(r.angle) * 60f;
                    p.y = r.y + (float) Math.sin(r.angle) * 60f;
                    p.angle = r.angle;
                    p.vx = (float) Math.cos(r.angle) * 520f; p.vy = (float) Math.sin(r.angle) * 520f;
                    p.life = 4.5f; p.owner = r.slot;
                    p.target = nearestEnemy(r);
                    projectiles.add(p);
                    emit(EV_MISSILE, r.x, r.y, 0, r.slot);
                } else {
                    int mineCount = 0;
                    for (Mine m : mines) if (m.owner == r.slot) mineCount++;
                    if (mineCount >= 3) return;
                    r.cd2 = CD2[2];
                    Mine m = new Mine();
                    m.x = r.x - (float) Math.cos(r.angle) * 70f;
                    m.y = r.y - (float) Math.sin(r.angle) * 70f;
                    m.owner = r.slot; m.armTime = 0.8f;
                    mines.add(m);
                    emit(EV_MINE, m.x, m.y, 0, r.slot);
                }
                break;
            case 3: // TESLA
                if (which == 1) {
                    r.cd1 = CD1[3]; emit(EV_TESLA, r.x, r.y, 0, r.slot);
                    Robot cur = r; float range = ARC_RADIUS;
                    List<Integer> hit = new ArrayList<>();
                    for (int chain = 0; chain < 3; chain++) {
                        Robot best = null; float bd = range;
                        for (Robot o : robots) {
                            if (o == null || !o.alive || o == r || hit.contains(o.slot)) continue;
                            float d = (float) Math.hypot(o.x - cur.x, o.y - cur.y);
                            if (d < bd) { bd = d; best = o; }
                        }
                        if (best == null) break;
                        float dmg = 16f - chain * 4f;
                        dmg = damageShown(best, dmg, r.slot);
                        emit(EV_DAMAGE, best.x, best.y - 50, dmg, best.slot);
                        emit(EV_TESLA, best.x, best.y, chain + 1, best.slot);
                        hit.add(best.slot); cur = best; range = CHAIN_RADIUS;
                    }
                } else {
                    r.cd2 = CD2[3]; r.shieldTime = 3.2f; emit(EV_EMP, r.x, r.y, 0, r.slot);
                    for (Robot o : robots) {
                        if (o == null || !o.alive || o == r) continue;
                        float d = (float) Math.hypot(o.x - r.x, o.y - r.y);
                        if (d < EMP_RADIUS) {
                            o.stunTime = Math.max(o.stunTime, 1.6f);
                            float shown = damageShown(o, 6f, r.slot);
                            emit(EV_DAMAGE, o.x, o.y - 50, shown, o.slot);
                        }
                    }
                }
                break;
        }
    }

    private void hammerWave(Robot r) {
        emit(EV_WAVE, r.x, r.y, 0, r.slot);
        for (Robot o : robots) {
            if (o == null || !o.alive || o == r) continue;
            float d = (float) Math.hypot(o.x - r.x, o.y - r.y);
            if (d < 300f) {
                float dmg = 11f * (1f - d / 420f);
                dmg = damageShown(o, dmg, r.slot);
                float nx = (o.x - r.x) / Math.max(1, d), ny = (o.y - r.y) / Math.max(1, d);
                o.vx += nx * 680f / TYPE_MASS[o.type]; o.vy += ny * 680f / TYPE_MASS[o.type];
                emit(EV_DAMAGE, o.x, o.y - 50, dmg, o.slot);
            }
        }
    }

    /** Um acionamento, três habilidades. Apenas a recarga do COMBO é alterada.
     *  Mantém as restrições físicas (alvo, destino livre e limite de minas).
     *  A onda do martelo sai no impacto, para não afastar o alvo antes do golpe. */
    private boolean useCombo(Robot r) {
        if (!comboEnabled || phase!=PH_FIGHT || !r.alive || r.stunTime>0 || r.cd4>0) return false;
        r.cd4=COMBO_CD;
        emit(EV_COMBO,r.x,r.y,0,r.slot);
        // Guarda timers já atualizados neste frame: poderes prontos seguem prontos,
        // e poderes em recarga continuam de onde estavam.
        float oldCd1=r.cd1,oldCd2=r.cd2,oldCd3=r.cd3;
        r.cd1=r.cd2=r.cd3=0;
        if (r.type==1) {
            useSuper(r);
            startHammer(r,true);
        } else if (r.type==3) {
            // Dreno primeiro para aproveitar energia antes que o arco derrube o alvo.
            useSuper(r); usePower(r,1); usePower(r,2);
        } else {
            usePower(r,1); usePower(r,2); useSuper(r);
        }
        r.cd1=oldCd1; r.cd2=oldCd2; r.cd3=oldCd3;
        return true;
    }

    /** Terceiro poder exclusivo; nenhuma habilidade altera o tempo da partida. */
    private void useSuper(Robot r) {
        if (phase!=PH_FIGHT || !r.alive || r.stunTime>0 || r.cd3>0) return;
        switch(r.type) {
            case 0: // VÓRTICE: aproxima os adversários da serra.
                emit(EV_VORTEX,r.x,r.y,0,r.slot);
                for(Robot o:robots) if(o!=null && o.alive && o!=r) {
                    float dx=r.x-o.x,dy=r.y-o.y,d=(float)Math.hypot(dx,dy);
                    if(d>1 && d<=VORTEX_RADIUS) {
                        float hp=o.hp;
                        damage(o,12f,r.slot);
                        float impulse=470f/TYPE_MASS[o.type];
                        o.vx+=dx/d*impulse; o.vy+=dy/d*impulse;
                        emit(EV_DAMAGE,o.x,o.y-50,hp-o.hp,o.slot);
                    }
                }
                break;
            case 1: // FORTALEZA: reduz 65% do dano por poucos segundos.
                r.shieldTime=Math.max(r.shieldTime,FORTRESS_SECONDS);
                emit(EV_FORTRESS,r.x,r.y,0,r.slot);
                break;
            case 2: { // SALTO: teletransporte curto, somente com destino livre.
                float range=blinkDistance(r);
                if(range<100f)return;
                emit(EV_BLINK,r.x,r.y,0,r.slot);
                r.x+=Math.cos(r.angle)*range; r.y+=Math.sin(r.angle)*range;
                r.rx=r.x;r.ry=r.y;r.vx=0;r.vy=0;
                emit(EV_BLINK,r.x,r.y,1,r.slot);
                break;
            }
            case 3: { // DRENO: converte energia perdida pelo alvo em vida.
                int target=nearestEnemy(r);
                if(target<0)return;
                Robot o=robots[target];
                if(Math.hypot(r.x-o.x,r.y-o.y)>DRAIN_RADIUS)return;
                emit(EV_DRAIN,r.x,r.y,0,r.slot);
                float hp=o.hp;
                damage(o,22f,r.slot);
                float lost=hp-o.hp;
                r.hp=Math.min(r.maxHp,r.hp+Math.min(16f,lost));
                emit(EV_DRAIN,o.x,o.y,1,o.slot);
                emit(EV_DAMAGE,o.x,o.y-50,lost,o.slot);
                break;
            }
            default:return;
        }
        r.cd3=CD3[r.type];
    }

    // O salto pode atravessar uma barreira, mas nunca termina nela,
    // em outro robô, mina inimiga, espinhos ou placa de fogo.
    private float blinkDistance(Robot r) {
        float dx=(float)Math.cos(r.angle),dy=(float)Math.sin(r.angle);
        float margin=WALL+r.radius()+8;
        outer: for(float d=BLINK_RANGE; d>=100f; d-=25f) {
            float x=r.x+dx*d,y=r.y+dy*d;
            if(x<margin||x>ARENA_W-margin||y<margin||y>ARENA_H-margin)continue;
            for(Robot o:robots) if(o!=null && o.alive && o!=r &&
                Math.hypot(o.x-x,o.y-y)<o.radius()+r.radius()+12)continue outer;
            for(Obstacle o:obstacles) {
                float ox=o.offset(x-o.x,Obstacle.HORIZONTAL),oy=o.offset(y-o.y,Obstacle.VERTICAL);
                float radius=o.type==Obstacle.FIRE?Obstacle.PAD_RADIUS:o.radius();
                if(Math.hypot(ox,oy)<radius+r.radius()+20)continue outer;
            }
            for(Mine m:mines) if(m.owner!=r.slot && Math.hypot(m.x-x,m.y-y)<130)continue outer;
            return d;
        }
        return 0;
    }

    private int nearestEnemy(Robot r) {
        int best = -1; float bd = 1e9f;
        for (Robot o : robots) {
            if (o == null || !o.alive || o == r) continue;
            float d = (float) Math.hypot(o.x - r.x, o.y - r.y);
            if (d < bd) { bd = d; best = o.slot; }
        }
        return best;
    }

    private void updateProjectiles(float dt) {
        for (int i = projectiles.size() - 1; i >= 0; i--) {
            Projectile p = projectiles.get(i);
            p.life -= dt;
            Robot tgt = (p.target >= 0 && p.target < MAX_PLAYERS) ? robots[p.target] : null;
            if (tgt != null && tgt.alive) {
                float want = (float) Math.atan2(tgt.y - p.y, tgt.x - p.x);
                p.angle = turnToward(p.angle, want, 3.4f * dt);
            }
            float sp = Math.min(760f, (float) Math.hypot(p.vx, p.vy) + 420f * dt);
            p.vx = (float) Math.cos(p.angle) * sp; p.vy = (float) Math.sin(p.angle) * sp;
            p.x += p.vx * dt; p.y += p.vy * dt;
            boolean boom = p.life <= 0 || p.x < WALL || p.x > ARENA_W - WALL || p.y < WALL || p.y > ARENA_H - WALL;
            for (Obstacle obstacle : obstacles) {
                if (obstacle.type == Obstacle.FIRE) continue;
                float dx = obstacle.offset(p.x - obstacle.x, Obstacle.HORIZONTAL);
                float dy = obstacle.offset(p.y - obstacle.y, Obstacle.VERTICAL);
                if (Math.hypot(dx, dy) <= obstacle.radius() + 12) boom = true;
            }
            for (Robot o : robots) {
                if (o == null || !o.alive || o.slot == p.owner) continue;
                if (Math.hypot(o.x - p.x, o.y - p.y) < o.radius() + 12f) { boom = true; break; }
            }
            if (boom) {
                emit(EV_MINE_BOOM, p.x, p.y, 0, p.owner);
                for (Robot o : robots) {
                    if (o == null || !o.alive || o.slot == p.owner) continue;
                    float d = (float) Math.hypot(o.x - p.x, o.y - p.y);
                    if (d < 130f) {
                        float dmg = 24f * (1f - d / 190f);
                        dmg = damageShown(o, dmg, p.owner);
                        float nx = (o.x - p.x) / Math.max(1, d), ny = (o.y - p.y) / Math.max(1, d);
                        o.vx += nx * 420f / TYPE_MASS[o.type]; o.vy += ny * 420f / TYPE_MASS[o.type];
                        emit(EV_DAMAGE, o.x, o.y - 50, dmg, o.slot);
                    }
                }
                projectiles.remove(i);
            }
        }
    }

    private void updateMines(float dt) {
        for (int i = mines.size() - 1; i >= 0; i--) {
            Mine m = mines.get(i);
            if (m.armTime > 0) { m.armTime -= dt; continue; }
            for (Robot o : robots) {
                if (o == null || !o.alive || o.slot == m.owner) continue;
                if (Math.hypot(o.x - m.x, o.y - m.y) < o.radius() + 16f) {
                    emit(EV_MINE_BOOM, m.x, m.y, 0, m.owner);
                    float dmg = 26f;
                    dmg = damageShown(o, dmg, m.owner);
                    float d = Math.max(1f, (float) Math.hypot(o.x - m.x, o.y - m.y));
                    o.vx += (o.x - m.x) / d * 620f / TYPE_MASS[o.type];
                    o.vy += (o.y - m.y) / d * 620f / TYPE_MASS[o.type];
                    emit(EV_DAMAGE, o.x, o.y - 50, dmg, o.slot);
                    mines.remove(i);
                    break;
                }
            }
        }
    }

    private void aiControl(Robot r, float dt) {
        BotDifficulty difficulty = training ? botDifficulty : BotDifficulty.MEDIUM;
        r.aiThink -= dt;
        // Cada item sorteia a própria latência de percepção para cada bot.
        // Atravessar fisicamente um item ainda permite recolhê-lo por acaso.
        if(powerupsEnabled)for(Powerup p:powerups){
            if(!p.noticed[r.slot]&&Powerup.LIFETIME-p.life>=p.noticeDelay[r.slot]){
                p.noticed[r.slot]=true;
                r.aiThink=0; // reage quando percebe, sem outra espera artificial
            }
        }
        int target = nearestEnemy(r);
        if (target < 0) { r.jx = 0; r.jy = 0; return; }
        Robot t = robots[target];
        float dx = t.x - r.x, dy = t.y - r.y;
        float dist = (float) Math.hypot(dx, dy);
        if (r.aiThink <= 0) {
            r.aiThink = difficulty.thinkMin + rnd.nextFloat() * difficulty.thinkVariation;
            // mira com erro e desvia as vezes; foge de minas proximas
            float err = (rnd.nextFloat() - 0.5f) * difficulty.aimError;
            r.aiTx = t.x + t.vx * difficulty.prediction + err;
            r.aiTy = t.y + t.vy * difficulty.prediction + err;
            // Bots também disputam itens que lhes sejam úteis e estejam ao alcance.
            if (powerupsEnabled) for (Powerup p : powerups) {
                if(!p.noticed[r.slot])continue;
                boolean useful = p.type == Powerup.HEALTH ? r.hp <= r.maxHp - Powerup.HEAL * .6f
                    : p.type==Powerup.SHIELD ? r.pickupShield < Powerup.SHIELD_HP * .4f : true;
                float pd = (float)Math.hypot(r.x-p.x, r.y-p.y);
                if (useful && pd < TYPE_SPEED[r.type] * (r.slowTime>0?Powerup.SLOW_FACTOR:1f) * Math.max(0f, p.life - .6f)) {
                    r.aiTx = p.x; r.aiTy = p.y;
                    break;
                }
            }
            for (Mine m : mines) {
                if (m.owner != r.slot && Math.hypot(m.x - r.x, m.y - r.y) < 150f) {
                    r.aiTx = r.x + (r.x - m.x) * 2f; r.aiTy = r.y + (r.y - m.y) * 2f;
                }
            }
            if (difficulty == BotDifficulty.HARD) {
                // Planeja uma rota pelo lado seguro das rodas antes de acelerar.
                planAroundSpikes(r);
            }
            // Combo reservado para uma boa oportunidade; IA fácil usa raramente.
            if (comboEnabled && r.cd4<=0 && r.cd1<=0 && r.cd2<=0 && r.cd3<=0
                && rnd.nextFloat() < (difficulty==BotDifficulty.HARD?.65f:difficulty==BotDifficulty.EASY?.07f:.25f)) {
                float fx=(float)Math.cos(r.angle),fy=(float)Math.sin(r.angle);
                boolean use=false;
                switch(r.type) {
                    case 0: use=dist<290 && dx*fx+dy*fy>dist*.7f
                        && (difficulty!=BotDifficulty.HARD || clearSpikePath(r.x,r.y,r.x+fx*510,r.y+fy*510,154)); break;
                    case 1: use=dist<185 && dx*fx+dy*fy>55 && Math.hypot(dx-fx*HAMMER_REACH,dy-fy*HAMMER_REACH)<75; break;
                    case 2: use=dist<450 && blinkDistance(r)>=100; break;
                    case 3: use=dist<EMP_RADIUS && r.hp<r.maxHp-10; break;
                }
                if(use)r.wantP4=true;
            }
            // poderes conforme distancia
            if (r.cd1 <= 0 && rnd.nextFloat() < difficulty.power1Chance) {
                boolean use = false;
                switch (r.type) {
                    case 0: use = dist < (difficulty == BotDifficulty.HARD ? 195f : 240f); break;
                    case 1:
                        float fx = (float)Math.cos(r.angle), fy = (float)Math.sin(r.angle);
                        if (difficulty == BotDifficulty.HARD) {
                            // Prevê o alvo na curta preparação da martelada;
                            // reduz o erro mesmo contra oponentes em movimento.
                            float px=dx+t.vx*HAMMER_IMPACT-r.vx*.12f;
                            float py=dy+t.vy*HAMMER_IMPACT-r.vy*.12f;
                            use = dist < 225f && px*fx+py*fy > 50f
                                && Math.hypot(px-fx*HAMMER_REACH,py-fy*HAMMER_REACH) < 70f;
                        } else use = dist < 165f && dx*fx+dy*fy > 55f
                            && Math.hypot(dx-fx*HAMMER_REACH,dy-fy*HAMMER_REACH) < 67f;
                        break;
                    case 2: use = dist > (difficulty == BotDifficulty.HARD ? 115f : 260f) && dist < 900f; break;
                    case 3: use = dist < 320f; break;
                }
                if (use) r.wantP1 = true;
            }
            if (r.cd2 <= 0 && rnd.nextFloat() < difficulty.power2Chance) {
                boolean use = false;
                switch (r.type) {
                    case 0: use = dist > 300f && dist < 650f;
                        if (use && difficulty == BotDifficulty.HARD) {
                            float fx=(float)Math.cos(r.angle), fy=(float)Math.sin(r.angle);
                            use=dx*fx+dy*fy>dist*.8f && clearSpikePath(r.x,r.y,r.x+fx*510,r.y+fy*510,154);
                        }
                        break;
                    case 1: use = dist < 260f; break;
                    case 2: use = dist < 420f; break;
                    case 3: use = dist < 250f || r.hp < r.maxHp * 0.35f; break;
                }
                if (use) r.wantP2 = true;
            }
            if(r.cd3<=0 && rnd.nextFloat() < (difficulty==BotDifficulty.HARD?.94f:
                    difficulty==BotDifficulty.EASY?.20f:.53f)) {
                boolean use=false;
                switch(r.type) {
                    case 0: use=dist<300 && dist>120;break;
                    case 1: use=dist<200 && r.shieldTime<=0;break;
                    case 2:
                        float fx=(float)Math.cos(r.angle),fy=(float)Math.sin(r.angle);
                        use=dist<280 && dx*fx+dy*fy<dist*-.25f && blinkDistance(r)>=100;
                        break;
                    case 3: use=dist<DRAIN_RADIUS && r.hp<r.maxHp-10;break;
                }
                if(use)r.wantP3=true;
            }
        }
        float mx = r.aiTx - r.x, my = r.aiTy - r.y;
        float m = (float) Math.hypot(mx, my);
        if (m > 10f) { r.jx = mx / m * difficulty.movement; r.jy = my / m * difficulty.movement; }
        else if (difficulty == BotDifficulty.HARD) { r.jx=0; r.jy=0; }
        // nao encosta na parede de proposito
        if (r.x < WALL + 130 && r.jx < 0) r.jx = 0.3f;
        if (r.x > ARENA_W - WALL - 130 && r.jx > 0) r.jx = -0.3f;
        if (r.y < WALL + 130 && r.jy < 0) r.jy = 0.3f;
        if (r.y > ARENA_H - WALL - 130 && r.jy > 0) r.jy = -0.3f;
        if (difficulty == BotDifficulty.HARD) steerAwayFromSpikes(r);
    }

    // Raio físico: 70 (roda) + 46 (robô). A margem de 44 compensa inércia,
    // intervalo entre decisões e mudanças de direção do alvo.
    private static final float SPIKE_CLEARANCE=160f, SPIKE_WAYPOINT=198f;
    private static final float NAV_MARGIN=WALL+128f;
    private static final int SPIKE_POINTS=12;

    private static float segmentDistanceSq(float ax,float ay,float bx,float by,float x,float y) {
        float dx=bx-ax,dy=by-ay, len=dx*dx+dy*dy;
        float u=len>0?Math.max(0,Math.min(1,((x-ax)*dx+(y-ay)*dy)/len)):0;
        float ex=ax+u*dx-x,ey=ay+u*dy-y;
        return ex*ex+ey*ey;
    }

    private boolean clearSpikePath(float ax,float ay,float bx,float by,float clearance) {
        for (Obstacle o:obstacles) if (o.type==Obstacle.SPIKES
                && segmentDistanceSq(ax,ay,bx,by,o.x,o.y)<clearance*clearance) return false;
        return true;
    }

    private static float navClamp(float value,float max) {
        return Math.max(NAV_MARGIN,Math.min(max-NAV_MARGIN,value));
    }

    /** Grafo de visibilidade pequeno: início, destino e até 36 pontos nos
     *  anéis seguros. Só é calculado se a rota direta cruzar uma roda.
     *  A IA persegue o primeiro desvio da rota mais curta, não fica
     *  simplesmente parada ou olhando para o obstáculo. */
    private void planAroundSpikes(Robot r) {
        int wheels=0;
        for(Obstacle o:obstacles) if(o.type==Obstacle.SPIKES) wheels++;
        if(wheels==0) return;
        float gx=navClamp(r.aiTx,ARENA_W),gy=navClamp(r.aiTy,ARENA_H);
        for(Obstacle o:obstacles) if(o.type==Obstacle.SPIKES) {
            float dx=r.x-o.x,dy=r.y-o.y,d=(float)Math.hypot(dx,dy);
            if(d<SPIKE_CLEARANCE+2) {
                // Se foi empurrado para perto da roda, primeiro sai radialmente.
                if(d<.001f){dx=1;dy=0;d=1;}
                r.aiTx=navClamp(o.x+dx/d*SPIKE_WAYPOINT,ARENA_W);
                r.aiTy=navClamp(o.y+dy/d*SPIKE_WAYPOINT,ARENA_H);
                return;
            }
            dx=gx-o.x;dy=gy-o.y;d=(float)Math.hypot(dx,dy);
            if(d<SPIKE_CLEARANCE+15) {
                // Adversário junto à roda não deve servir de isca.
                if(d<.001f){dx=r.x-o.x;dy=r.y-o.y;d=(float)Math.hypot(dx,dy);}
                gx=navClamp(o.x+dx/Math.max(1,d)*(SPIKE_CLEARANCE+19),ARENA_W);
                gy=navClamp(o.y+dy/Math.max(1,d)*(SPIKE_CLEARANCE+19),ARENA_H);
            }
        }
        r.aiTx=gx;r.aiTy=gy;
        if(clearSpikePath(r.x,r.y,gx,gy,SPIKE_CLEARANCE))return;

        int capacity=2+wheels*SPIKE_POINTS;
        float[] xs=new float[capacity],ys=new float[capacity],cost=new float[capacity];
        int[] previous=new int[capacity];
        boolean[] done=new boolean[capacity];
        xs[0]=r.x;ys[0]=r.y;xs[1]=gx;ys[1]=gy;
        int count=2;
        for(Obstacle o:obstacles) if(o.type==Obstacle.SPIKES) {
            for(int k=0;k<SPIKE_POINTS;k++) {
                double a=2*Math.PI*k/SPIKE_POINTS;
                float x=o.x+(float)Math.cos(a)*SPIKE_WAYPOINT;
                float y=o.y+(float)Math.sin(a)*SPIKE_WAYPOINT;
                if(x<NAV_MARGIN || x>ARENA_W-NAV_MARGIN || y<NAV_MARGIN || y>ARENA_H-NAV_MARGIN
                        || !clearSpikePath(x,y,x,y,SPIKE_CLEARANCE))continue;
                xs[count]=x;ys[count++]=y;
            }
        }
        java.util.Arrays.fill(cost,Float.POSITIVE_INFINITY);
        java.util.Arrays.fill(previous,-1);
        cost[0]=0;
        for(int i=0;i<count;i++) {
            int u=-1;float best=Float.POSITIVE_INFINITY;
            for(int j=0;j<count;j++) if(!done[j]&&cost[j]<best){best=cost[j];u=j;}
            if(u<0||u==1)break;
            done[u]=true;
            for(int v=1;v<count;v++) if(!done[v]&&u!=v
                    &&clearSpikePath(xs[u],ys[u],xs[v],ys[v],SPIKE_CLEARANCE)) {
                float candidate=best+(float)Math.hypot(xs[u]-xs[v],ys[u]-ys[v]);
                // Preferência leve por continuar na direção atual, para
                // evitar trocar de lado a cada nova previsão do oponente.
                if(u==0&&v!=1) {
                    float dx=xs[v]-xs[u],dy=ys[v]-ys[u],len=(float)Math.hypot(dx,dy);
                    if(len>1)candidate+=Math.max(0,-(dx*r.vx+dy*r.vy)/len)*.13f;
                }
                if(candidate<cost[v]){cost[v]=candidate;previous[v]=u;}
            }
        }
        if(previous[1]>=0) {
            int node=1;
            while(previous[node]>0)node=previous[node];
            r.aiTx=xs[node];r.aiTy=ys[node];
        } else {
            // Espaço muito apertado: segue um ponto alcançável que mais
            // aproxima do alvo; o controle reativo continua evitando contato.
            float best=Float.POSITIVE_INFINITY;
            for(int i=2;i<count;i++) if(clearSpikePath(r.x,r.y,xs[i],ys[i],SPIKE_CLEARANCE)){
                float d=(float)Math.hypot(xs[i]-gx,ys[i]-gy);
                if(d<best){best=d;r.aiTx=xs[i];r.aiTy=ys[i];}
            }
        }
    }

    /** A previsão de inércia é feita a cada quadro, não somente no
     *  próximo cálculo de rota. Não altera a física nem imuniza o bot. */
    private void steerAwayFromSpikes(Robot r) {
        for(Obstacle o:obstacles) if(o.type==Obstacle.SPIKES) {
            float dx=r.x-o.x,dy=r.y-o.y,d=(float)Math.hypot(dx,dy);
            if(d>270)continue;
            if(d<.001f){dx=1;dy=0;d=1;}
            float nx=dx/d,ny=dy/d;
            float future=segmentDistanceSq(r.x,r.y,r.x+r.vx*.30f+r.jx*35,
                r.y+r.vy*.30f+r.jy*35,o.x,o.y);
            float radial=r.vx*nx+r.vy*ny;
            if(d<145 || (future<154*154 && radial<0)) {
                // Freia/afasta em caso de aproximação perigosa; mantém
                // uma componente tangencial para continuar o contorno.
                float tangential=r.jx*(-ny)+r.jy*nx;
                float out=d<145?.92f:.68f;
                float side=Math.max(-.72f,Math.min(.72f,tangential));
                float x=nx*out-ny*side,y=ny*out+nx*side;
                float mag=Math.max(1,(float)Math.hypot(x,y));
                r.jx=x/mag;r.jy=y/mag;
            }
        }
    }

    public static float turnToward(float cur, float target, float maxStep) {
        if (Float.isNaN(cur) || Float.isInfinite(cur)) cur = 0;
        if (Float.isNaN(target) || Float.isInfinite(target)) return cur;
        float twoPi = (float) (2 * Math.PI);
        float diff = (target - cur) % twoPi;
        if (diff > Math.PI) diff -= twoPi;
        if (diff < -Math.PI) diff += twoPi;
        if (diff > maxStep) diff = maxStep;
        if (diff < -maxStep) diff = -maxStep;
        float a = (cur + diff) % twoPi;
        if (a > Math.PI) a -= twoPi;
        if (a < -Math.PI) a += twoPi;
        return a;
    }
}
