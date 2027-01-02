package com.bruno.smash;

/**
 * Procedural, low-poly geometry for the industrial arena.
 * All models share the same coordinate system as the simulation: X/Z are the
 * ground plane, Y is height; the nose of each robot points towards +X.
 * Interleaved non-indexed triangles: xyz, normal xyz, linear material RGB.
 * Geometry is generated once and cached; none of these routines run per frame.
 */
public final class ArenaModels {
    private ArenaModels() {}

    private static final int STEEL = 0x687a8d, DARK = 0x222b37, BLACK = 0x121a24;
    private static final int SILVER = 0xa1b6c5, GUNMETAL = 0x394a59, EDGE = 0x8295a2;
    private static final int CYAN = 0x43e1f4, CYAN_HI = 0xbbfaff, AMBER = 0xffb447;
    private static final int[] PLAYER = {0xd8343c, 0x286eea, 0x32ba6d, 0xe5aa28};

    private static final float[][] ROBOT = new float[16][];
    private static final float[][] OBSTACLE = new float[4][];
    private static final float[][] HAMMER = new float[4][];
    private static final float[][] WRECK = new float[16][];
    private static float[] ARENA, PROJECTILE;
    private static final float[][] MINES = new float[4][], POWERUPS = new float[4][];

    public static synchronized float[] robot(int type, int slot) {
        int i = Math.max(0, Math.min(3, type)) * 4 + Math.max(0, Math.min(3, slot));
        if (ROBOT[i] == null) ROBOT[i] = buildRobot(i / 4, i % 4, false).array();
        return ROBOT[i];
    }
    public static synchronized float[] arena() {
        if (ARENA == null) ARENA = buildArena().array();
        return ARENA;
    }
    public static synchronized float[] obstacle(int type) {
        int i = Math.max(0, Math.min(3, type));
        if (OBSTACLE[i] == null) OBSTACLE[i] = buildObstacle(i).array();
        return OBSTACLE[i];
    }
    public static synchronized float[] mine(int slot) {
        int iSlot = Math.max(0, Math.min(3, slot));
        int team = PLAYER[iSlot];
        if (MINES[iSlot] == null) {
            Mesh m = new Mesh();
            m.cylinder(1, 0, 2, 0, 19, 4, 12, BLACK, BLACK);
            m.cylinder(1, 0, 6, 0, 17, 5, 12, team, mix(team, 0xffffff, .28f));
            m.cylinder(1, 0, 10, 0, 9, 4, 10, team, mix(team, 0xffffff, .55f));
            m.ring(0, 0, 12.1f, 11, 16, 12, team, 0, 360);
            for (int i = 0; i < 4; i++) {
                double a = i * Math.PI / 2;
                m.box((float)Math.cos(a)*13, 9, (float)Math.sin(a)*13,
                    5, 2, 5, 0.5f, BLACK, SILVER);
            }
            MINES[iSlot] = m.array();
        }
        return MINES[iSlot];
    }
    public static synchronized float[] powerup(int type) {
        int i=Math.max(0,Math.min(3,type));
        if(POWERUPS[i]==null) {
            Mesh m=new Mesh();
            int col=i==0?0xf95467:i==1?0x57c9ff:i==2?0xffd552:0xb393ff, light=i==0?0xffb9c7:i==1?0xbbf4ff:i==2?0xfff2b2:0xe7dbff;
            m.cylinder(1,0,4,0,26,7,16,BLACK,GUNMETAL);
            m.ring(0,0,8.1f,22,29,24,col,0,360);
            float[][] symbol=i==0?new float[][]{
                {0,-10},{-10,-20},{-20,-16},{-23,-7},{-18,3},{0,20},
                {18,3},{23,-7},{20,-16},{10,-20}
            }:i==1?new float[][]{{-18,-17},{0,-21},{18,-17},{16,5},{9,15},{0,22},{-9,15},{-16,5}}:
                i==2?new float[][]{{3,-23},{-16,4},{-3,4},{-8,24},{17,-5},{4,-5}}:
                new float[][]{{-17,-19},{17,-19},{17,-13},{6,0},{17,13},{17,19},{-17,19},{-17,13},{-6,0},{-17,-13}};
            m.profile(symbol,10,21,2,mix(col,BLACK,.28f),light);
            POWERUPS[i]=m.array();
        }
        return POWERUPS[i];
    }
    public static synchronized float[] projectile() {
        if (PROJECTILE == null) {
            Mesh m = new Mesh();
            m.cylinder(0, -3, 10, 0, 6, 24, 10, GUNMETAL, SILVER);
            m.cylinder(0, 11, 10, 0, 5.5f, 5, 10, STEEL, AMBER);
            m.cylinder(0, -17, 10, 0, 6.5f, 5, 10, DARK, CYAN_HI);
            // Decorative miniature fins on the arcade projectile.
            m.box(-13, 10, 0, 9, 3, 20, 1, DARK, SILVER);
            m.box(-13, 10, 0, 9, 18, 3, 1, DARK, SILVER);
            PROJECTILE = m.array();
        }
        return PROJECTILE;
    }
    public static synchronized float[] hammer(int slot) {
        int i = Math.max(0, Math.min(3, slot));
        if (HAMMER[i] == null) {
            Mesh m = new Mesh();
            hammerArm(m, PLAYER[i], 105);
            HAMMER[i] = m.array();
        }
        return HAMMER[i];
    }
    public static synchronized float[] wreck(int type, int slot) {
        int i = Math.max(0, Math.min(3, type)) * 4 + Math.max(0, Math.min(3, slot));
        if (WRECK[i] == null) {
            float[] d = robot(i / 4, i % 4).clone();
            for (int v = 0; v < d.length; v += 9) {
                d[v+1] *= .42f;
                // The transformed normal follows the compressed height axis.
                float ny = d[v+4] / .42f;
                float inv = 1f / (float)Math.sqrt(d[v+3]*d[v+3] + ny*ny + d[v+5]*d[v+5]);
                d[v+3] *= inv; d[v+4] = ny*inv; d[v+5] *= inv;
                float gray = (d[v+6]+d[v+7]+d[v+8])/3f;
                d[v+6] = (.65f*gray+.35f*d[v+6])*.37f;
                d[v+7] = (.65f*gray+.35f*d[v+7])*.34f;
                d[v+8] = (.65f*gray+.35f*d[v+8])*.31f;
            }
            WRECK[i] = d;
        }
        return WRECK[i];
    }

    private static int mix(int a, int b, float t) {
        return (((int)((a>>16&255)*(1-t)+(b>>16&255)*t))<<16)
            | (((int)((a>>8&255)*(1-t)+(b>>8&255)*t))<<8)
            | ((int)((a&255)*(1-t)+(b&255)*t));
    }

    private static Mesh buildRobot(int type, int slot, boolean damaged) {
        Mesh m = new Mesh();
        int team = PLAYER[slot], lighter = mix(team, 0xffffff, .20f), dusk = mix(team, BLACK, .38f);
        // A low floating chassis gives each bot readable ground contact and undercut.
        float[][] hull;
        if (type == 0) hull = new float[][] {{-39,-23},{-32,-33},{19,-33},{42,-21},{42,21},{19,33},{-32,33},{-39,23}};
        else if (type == 1) hull = new float[][] {{-35,-30},{-24,-38},{22,-38},{40,-23},{40,23},{22,38},{-24,38},{-35,30}};
        else if (type == 2) hull = new float[][] {{-42,-18},{-30,-30},{23,-30},{39,-14},{43,0},{39,14},{23,30},{-30,30},{-42,18}};
        else hull = new float[][] {{-38,-13},{-26,-31},{0,-38},{27,-25},{42,0},{27,25},{0,38},{-26,31},{-38,13}};
        m.profile(hull, 5, 26, 5, BLACK, dusk);
        m.profile(hull, 19, type == 1 ? 35 : 31, 5, dusk, team);

        if (type == 0 || type == 1) {
            // Reinforced track housings: angled corners, separate pads and recessed hubcaps.
            for (int s : new int[]{-1,1}) {
                float z = s*(type == 1 ? 39 : 35);
                m.box(-2, 10.6f, z, type == 1 ? 67 : 73, 21, 17, 4, BLACK, GUNMETAL);
                for (int j = -3; j <= 3; j++)
                    m.box(j*9.1f-1, 21.8f, z, 5.1f, 2.8f, 16.8f, .6f, DARK, EDGE);
                for (int j = -1; j <= 1; j++) {
                    m.cylinder(2, j*23, 10, z+s*8.4f, 7, 2.8f, 10, BLACK, STEEL);
                    m.cylinder(2, j*23, 10, z+s*10.0f, 3, 2.4f, 8, DARK, SILVER);
                }
                m.box(-16, 25, z-s*3, 31, 5, 6, 1, dusk, lighter);
            }
        } else if (type == 2) {
            for (int j : new int[]{-24,24}) for (int s : new int[]{-1,1}) {
                float z = s*32;
                m.cylinder(2, j, 12, z, 12.5f, 15, 12, BLACK, DARK);
                m.cylinder(2, j, 12, z+s*7.5f, 8, 3, 10, GUNMETAL, SILVER);
                m.cylinder(2, j, 12, z+s*9.4f, 3.4f, 2.4f, 8, DARK, team);
                m.box(j, 25, z-s*1.5f, 29, 9, 17, 4, dusk, team);
            }
        } else {
            // Hover pods, angular vents and four emissive-looking thruster bands.
            for (int j : new int[]{-21,21}) for (int s : new int[]{-1,1}) {
                float z=s*32;
                m.box(j, 11, z, 30, 15, 18, 4, BLACK, DARK);
                m.box(j, 3, z, 19, 2, 15, 1, 0x176583, CYAN);
                m.box(j, 21, z, 31, 9, 18, 3, dusk, lighter);
                m.box(j-7, 26, z, 4, 2, 12, .5f, DARK, CYAN);
            }
        }

        // Nose lights and rear cooling vents remain readable in the tilted view.
        for (int s : new int[]{-1,1}) {
            m.box(32, 28, s*18, 10, 5, 8, 1, BLACK, CYAN_HI);
            m.box(-30, 27, s*16, 7, 5, 8, 1, BLACK, 0xff7951);
        }
        m.box(-23, 32, 0, 22, 5, 22, 4, DARK, GUNMETAL);
        for (int j = -2; j <= 2; j++)
            m.box(-23+j*3.2f, 35, 0, 1.4f, 1.2f, 18, .2f, BLACK, EDGE);

        if (type == 0) {
            // Wedge with a rotor housing, front serrated arcade tool, hydro covers.
            m.profile(new float[][] {{-12,-22},{21,-25},{42,-14},{42,14},{21,25},{-12,22}}, 28, 40, 4, DARK, lighter);
            for (int s : new int[]{-1,1}) {
                m.box(30, 26, s*17, 36, 11, 8, 2, GUNMETAL, SILVER);
                m.box(43, 31, s*17, 11, 4, 8, 1, dusk, team);
            }
            m.cylinder(1, 49, 16, 0, 23, 5, 16, DARK, SILVER);
            m.cylinder(1, 49, 21, 0, 17, 5, 14, GUNMETAL, STEEL);
            for(int j=0;j<14;j++) {
                double a = j*Math.PI*2/14;
                float x=(float)Math.cos(a), z=(float)Math.sin(a);
                float x1=(float)Math.cos(a+.23), z1=(float)Math.sin(a+.23);
                m.tri(new float[]{49+x*22,19,z*22},new float[]{49+x*29,19,z*29},
                    new float[]{49+x1*22,19,z1*22}, SILVER, 0,1,0);
            }
            m.cylinder(1, 49, 24, 0, 6, 5, 10, DARK, AMBER);
        } else if (type == 1) {
            m.profile(new float[][] {{-15,-26},{23,-26},{31,-16},{31,16},{23,26},{-15,26},{-22,16},{-22,-16}},
                29, 43, 7, dusk, lighter);
            m.cylinder(1, 1, 44, 0, 17, 8, 14, GUNMETAL, SILVER);
            m.cylinder(1, 1, 49, 0, 11, 5, 12, BLACK, AMBER);
            // Pivot stays on the body; the arm is separately pitched in the renderer.
            m.cylinder(2, 0, 48, 0, 9, 24, 12, GUNMETAL, SILVER);
            m.box(25, 39, 0, 9, 6, 21, 2, BLACK, AMBER);
        } else if (type == 2) {
            m.profile(new float[][] {{-18,-21},{19,-23},{29,-8},{29,8},{19,23},{-18,21}},
                30, 41, 4, dusk, lighter);
            for (int s : new int[]{-1,1}) {
                m.box(4, 43, s*12, 32, 17, 13, 3, DARK, team);
                m.cylinder(0, 23, 44, s*12, 6.5f, 24, 12, GUNMETAL, SILVER);
                m.cylinder(0, 35.4f, 44, s*12, 7.5f, 4.2f, 12, DARK, STEEL);
                m.cylinder(0, 38, 44, s*12, 4.1f, 2, 10, BLACK, BLACK);
                m.box(-9, 51, s*12, 8, 3, 9, 1, dusk, AMBER);
            }
            m.box(-23, 37, 0, 13, 5, 17, 3, BLACK, SILVER);
        } else {
            // Compact exposed energy core, cool ceramic clamps and alternating coils.
            m.cylinder(1, 7, 31, 0, 24, 8, 16, GUNMETAL, dusk);
            m.cylinder(1, 7, 40, 0, 17, 16, 14, BLACK, CYAN);
            m.cylinder(1, 7, 49, 0, 13, 4, 14, SILVER, CYAN_HI);
            m.ring(7,0,52,7,19,16,CYAN_HI,0,360);
            m.cylinder(1, 7, 54, 0, 8, 5, 12, 0x156181, CYAN_HI);
            for (int j = 0; j < 4; j++) {
                double a = j*Math.PI/2;
                float x=7+22*(float)Math.cos(a), z=22*(float)Math.sin(a);
                m.box(x, 36, z, 8, 14, 8, 1, BLACK, SILVER);
                m.box(x, 44, z, 5, 3, 5, .5f, DARK, CYAN);
            }
            m.box(-24, 38, 0, 15, 7, 13, 2, dusk, lighter);
        }

        // A few common inset fasteners and trim details; geometry, no textures.
        for (int s : new int[]{-1,1}) {
            m.box(-8, 33, s*25, 20, 3, 3.8f, .7f, BLACK, SILVER);
            m.box(11, 33, s*25, 7, 3, 3.8f, .7f, BLACK, team);
        }
        return m;
    }

    // Local origin is the hinge. Positive pitch lifts the head in Y.
    private static void hammerArm(Mesh m, int team, float length) {
        m.box(length*.5f, 0, 0, length, 10, 12, 2, BLACK, SILVER);
        m.box(length*.55f, 6, 0, length*.73f, 3, 6, .7f, STEEL, AMBER);
        m.box(length, 0, 0, 25, 23, 58, 5, DARK, team);
        m.box(length, 12, 0, 18, 4, 47, 2, GUNMETAL, SILVER);
        for (int side : new int[]{-1,1})
            m.box(length, 0, side*27, 20, 17, 6, 1, BLACK, team);
    }

    private static Mesh buildObstacle(int type) {
        Mesh m = new Mesh();
        if (type < 2) {
            // Rounded barricade ends fit the capsule collision shape.
            float half = 78, r = 34;
            float[][] path = new float[16][2];
            for (int i=0;i<8;i++) {
                double a=-Math.PI/2+i*Math.PI/7;
                path[i][0]=half+(float)Math.cos(a)*r;
                path[i][1]=(float)Math.sin(a)*r;
                a=Math.PI/2+i*Math.PI/7;
                path[i+8][0]=-half+(float)Math.cos(a)*r;
                path[i+8][1]=(float)Math.sin(a)*r;
            }
            m.profile(path,0,10,3,BLACK,DARK);
            m.profile(path,8,29,5,GUNMETAL,STEEL);
            m.box(0,32,0,143,5,44,2,BLACK,DARK);
            for(int i=-3;i<=3;i++) {
                m.box(i*20,35.1f,0,8,2,38,.2f,BLACK,AMBER);
            }
            for (int s:new int[]{-1,1}) {
                m.cylinder(1,s*84,32,0,10,4,10,DARK,SILVER);
                m.cylinder(1,s*84,35,0,4,2,8,DARK,CYAN_HI);
            }
            if (type == 1) m.rotateY90();
        } else if (type == 2) {
            m.cylinder(1,0,4,0,50,8,16,BLACK,DARK);
            m.cylinder(1,0,11,0,48,11,16,GUNMETAL,STEEL);
            for (int j=0;j<12;j++) {
                double a=j*Math.PI/6;
                float x=(float)Math.cos(a), z=(float)Math.sin(a);
                float xx=(float)Math.cos(a+.25), zz=(float)Math.sin(a+.25);
                float[] tip={70*x,17,70*z};
                float[] left={44*xx,12,44*zz}, right={44*x,12,44*z};
                float[] spine={45*x,26,45*z};
                m.tri(left,tip,spine,SILVER,0,1,0);
                m.tri(right,spine,tip,EDGE,0,1,0);
                m.tri(left,right,tip,GUNMETAL,0,-1,0);
            }
            m.cylinder(1,0,21,0,35,7,16,0x7a232b,0x9d4244);
            m.ring(0,0,25,27,33,16,AMBER,0,360);
            m.cylinder(1,0,26,0,20,10,12,BLACK,SILVER);
            m.cylinder(1,0,33,0,6,5,8,DARK,AMBER);
        } else {
            m.cylinder(1,0,3,0,76,6,20,BLACK,DARK);
            m.cylinder(1,0,7,0,72,7,20,GUNMETAL,STEEL);
            m.ring(0,0,10.8f,60,68,24,AMBER,0,360);
            m.cylinder(1,0,10,0,53,6,16,BLACK,0x8f3023);
            for (int j=-3;j<=3;j++)
                m.box(0,14,j*12,75-(float)Math.abs(j)*9,3,6,1,BLACK,GUNMETAL);
            for(int j=0;j<8;j++)
                m.ring(0,0,11,69,73,2,BLACK,j*45+16,10);
        }
        return m;
    }

    private static Mesh buildArena() {
        Mesh m = new Mesh();
        // Tiled machine room deck. Thin seams expose a darker under-floor base.
        m.groundRect(0,0,1600,1000,-1,0x111c27);
        int cols=14, rows=8;
        float l=52, t=52, dx=(1600-104)/(float)cols, dz=(1000-104)/(float)rows;
        int[] palette={0x30414f,0x344652,0x394955,0x2e3d4a,0x3a4c5a,0x32434d};
        for(int i=0;i<cols;i++) for(int j=0;j<rows;j++) {
            float x=l+i*dx, z=t+j*dz;
            int h=(i*131+j*71+i*j*29)&0x7fffffff;
            int col=palette[h%palette.length];
            m.groundRect(x+1.8f,z+1.8f,x+dx-1.8f,z+dz-1.8f,0,col);
            // Soft contrasting machined edges and inset plate lines.
            m.groundRect(x+2,z+2,x+dx-2,z+4,0.15f,mix(col,0x8094a0,.24f));
            m.groundRect(x+dx-4,z+4,x+dx-2,z+dz-2,0.15f,mix(col,DARK,.4f));
            if((h%5)==0) {
                for(int g=0;g<3;g++) {
                    m.groundRect(x+11+g*7,z+11,x+14+g*7,z+31,.2f,0x202f3b);
                }
                m.groundRect(x+dx-16,z+dz-16,x+dx-10,z+dz-10,.15f,0x61737b);
            }
        }
        // Distinct central reactor ring in the floor, with broken cyan lanes.
        m.ring(800,500,.45f,190,204,64,0x1b2834,0,360);
        m.ring(800,500,.6f,194,197,64,0x6b8392,0,360);
        m.ring(800,500,.6f,145,148,56,0x72818d,0,360);
        m.ring(800,500,.6f,112,116,48,0x273a46,0,360);
        for (int j=0;j<8;j++) {
            m.ring(800,500,.75f,201,205,8,j%2==0?0x469fb4:0x507182,j*45+5,29);
            m.ring(800,500,.75f,166,170,8,0x5b7480,j*45+14,19);
        }
        // Hexagonal inset pattern with a central neutral insignia.
        m.ring(800,500,.7f,43,47,6,0x90a4ac,0,360);
        m.ring(800,500,.65f,25,29,6,0x507a86,0,360);
        m.groundRect(750,497,850,503,.6f,0x485e6a);
        m.groundRect(797,450,803,550,.6f,0x485e6a);
        for(float x:new float[]{220,1380}) for(float z:new float[]{220,780}) {
            m.ring(x,z,.5f,66,70,32,0x1c2d3a,0,360);
            for(int j=0;j<4;j++) m.ring(x,z,.6f,66,69,7,0x6596a7,j*90+16,55);
            m.ring(x,z,.5f,43,45,24,0x586d7a,0,360);
        }
        // Long lane markings run just inside the collision boundary.
        for(int i=0;i<20;i++) {
            float x=64+i*74;
            for(float z:new float[]{62,932}) {
                m.groundRect(x,z,x+40,z+6,.4f,0x243340);
                m.groundRect(x,z,x+27,z+3,.6f,0xc39848);
            }
        }
        for(int i=0;i<12;i++) {
            float z=74+i*72;
            for(float x:new float[]{62,1532}) {
                m.groundRect(x,z,x+6,z+40,.4f,0x243340);
                m.groundRect(x,z,x+3,z+27,.6f,0xc39848);
            }
        }

        // Heavy modular walls, low profile to preserve the top-down visibility.
        m.box(800,6,26,1600,12,52,3,BLACK,DARK);
        m.box(800,6,974,1600,12,52,3,BLACK,DARK);
        m.box(26,6,500,52,12,896,3,BLACK,DARK);
        m.box(1574,6,500,52,12,896,3,BLACK,DARK);
        for(int i=0;i<16;i++) {
            float x=50+i*100;
            for(float z:new float[]{22,978}) {
                m.box(x,18,z,94,23,42,5,GUNMETAL,STEEL);
                m.box(x,31,z,78,4,27,1,BLACK,DARK);
                // Three narrow inlaid strips illuminate each wall bay.
                m.groundRect(x-32,z-3,x-5,z+3,33.2f,0x3893a5);
                m.groundRect(x+5,z-3,x+32,z+3,33.2f,0x60bece);
                for(int s:new int[]{-1,1}) m.box(x+s*45,21,z,6,19,44,1,BLACK,EDGE);
            }
        }
        for(int i=0;i<9;i++) {
            float z=100+i*100;
            for(float x:new float[]{22,1578}) {
                m.box(x,18,z,42,23,94,5,GUNMETAL,STEEL);
                m.box(x,31,z,27,4,78,1,BLACK,DARK);
                m.groundRect(x-3,z-32,x+3,z-5,33.2f,0x3893a5);
                m.groundRect(x-3,z+5,x+3,z+32,33.2f,0x60bece);
                for(int s:new int[]{-1,1}) m.box(x,21,z+s*45,44,19,6,1,BLACK,EDGE);
            }
        }
        for(float x:new float[]{25,1575}) for(float z:new float[]{25,975}) {
            m.cylinder(1,x,23,z,24,38,12,DARK,STEEL);
            m.cylinder(1,x,43,z,17,5,12,BLACK,AMBER);
            m.cylinder(1,x,47,z,7,4,10,DARK,CYAN_HI);
        }
        return m;
    }

    private static final class Mesh {
        private float[] a=new float[8192];
        private int n=0;
        float[] array() { return java.util.Arrays.copyOf(a,n); }
        void ensure(int k) { if(n+k>a.length) a=java.util.Arrays.copyOf(a,Math.max(n+k,a.length*2)); }
        void vertex(float[] p,float nx,float ny,float nz,int col) {
            ensure(9);
            a[n++]=p[0]; a[n++]=p[1]; a[n++]=p[2];
            a[n++]=nx; a[n++]=ny; a[n++]=nz;
            a[n++]=((col>>16)&255)/255f; a[n++]=((col>>8)&255)/255f; a[n++]=(col&255)/255f;
        }
        void tri(float[] p,float[] q,float[] r,int col,float hx,float hy,float hz) {
            float ux=q[0]-p[0], uy=q[1]-p[1], uz=q[2]-p[2];
            float vx=r[0]-p[0], vy=r[1]-p[1], vz=r[2]-p[2];
            float nx=uy*vz-uz*vy, ny=uz*vx-ux*vz, nz=ux*vy-uy*vx;
            float len=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
            if(len<.00001f) return;
            nx/=len; ny/=len; nz/=len;
            if(nx*hx+ny*hy+nz*hz<0) {
                float[] tmp=q;q=r;r=tmp;nx=-nx;ny=-ny;nz=-nz;
            }
            vertex(p,nx,ny,nz,col); vertex(q,nx,ny,nz,col); vertex(r,nx,ny,nz,col);
        }
        void quad(float[] p,float[] q,float[] r,float[] s,int col,float hx,float hy,float hz) {
            tri(p,q,r,col,hx,hy,hz); tri(p,r,s,col,hx,hy,hz);
        }
        void groundRect(float x,float z,float x2,float z2,float y,int col) {
            quad(new float[]{x,y,z},new float[]{x2,y,z},new float[]{x2,y,z2},
                new float[]{x,y,z2},col,0,1,0);
        }
        void ring(float x,float z,float y,float in,float out,int segments,int col,float begin,float degrees) {
            for(int i=0;i<segments;i++) {
                double b = (begin+degrees*i/(float)segments)*Math.PI/180;
                double c = (begin+degrees*(i+1)/(float)segments)*Math.PI/180;
                float u=(float)Math.cos(b),v=(float)Math.sin(b),s=(float)Math.cos(c),t=(float)Math.sin(c);
                quad(new float[]{x+in*u,y,z+in*v},new float[]{x+out*u,y,z+out*v},
                    new float[]{x+out*s,y,z+out*t},new float[]{x+in*s,y,z+in*t},col,0,1,0);
            }
        }
        void box(float x,float y,float z,float sx,float sy,float sz,float bevel,int side,int top) {
            float hx=sx*.5f,hz=sz*.5f;
            // Small details read just as well as simple cuboids. This trims
            // hundreds of unnecessary bevel triangles from every robot.
            if (bevel <= 2f) {
                float lo=y-sy*.5f, hi=y+sy*.5f;
                float[] a={x-hx,lo,z-hz}, b={x+hx,lo,z-hz}, c={x+hx,lo,z+hz}, d={x-hx,lo,z+hz};
                float[] e={x-hx,hi,z-hz}, f={x+hx,hi,z-hz}, g={x+hx,hi,z+hz}, h={x-hx,hi,z+hz};
                quad(a,b,c,d,side,0,-1,0); quad(e,f,g,h,top,0,1,0);
                quad(a,b,f,e,side,0,0,-1); quad(b,c,g,f,side,1,0,0);
                quad(c,d,h,g,side,0,0,1); quad(d,a,e,h,side,-1,0,0);
                return;
            }
            float b=Math.min(Math.min(hx,hz)*.48f,bevel);
            float[][] p={{x-hx+b,z-hz},{x+hx-b,z-hz},{x+hx,z-hz+b},{x+hx,z+hz-b},
                {x+hx-b,z+hz},{x-hx+b,z+hz},{x-hx,z+hz-b},{x-hx,z-hz+b}};
            profile(p,y-sy*.5f,y+sy*.5f,Math.min(bevel,sy*.28f),side,top);
        }
        void profile(float[][] p,float bottom,float top,float bevel,int side,int cap) {
            int l=p.length;
            float x=0,z=0;
            for(float[] v:p){x+=v[0];z+=v[1];}
            x/=l;z/=l;
            float maxX=0,maxZ=0;
            for(float[] v:p){maxX=Math.max(maxX,Math.abs(v[0]-x));maxZ=Math.max(maxZ,Math.abs(v[1]-z));}
            float kx=Math.max(.65f,1-bevel/Math.max(.001f,maxX));
            float kz=Math.max(.65f,1-bevel/Math.max(.001f,maxZ));
            bevel=Math.min((top-bottom)*.45f,bevel);
            float[][][] rings=new float[3][l][3];
            for(int j=0;j<l;j++){
                float xx=p[j][0],zz=p[j][1];
                rings[0][j]=new float[]{xx,bottom,zz};
                rings[1][j]=new float[]{xx,top-bevel,zz};
                rings[2][j]=new float[]{x+(xx-x)*kx,top,z+(zz-z)*kz};
            }
            for(int r=0;r<2;r++) for(int j=0;j<l;j++) {
                int k=(j+1)%l;
                float hx=(p[j][0]+p[k][0])/2-x,hz=(p[j][1]+p[k][1])/2-z;
                int color=r==1?mix(side,cap,.38f):side;
                quad(rings[r][j],rings[r][k],rings[r+1][k],rings[r+1][j],color,hx,0,hz);
            }
            for(int j=1;j<l-1;j++){
                tri(rings[2][0],rings[2][j],rings[2][j+1],cap,0,1,0);
                tri(rings[0][0],rings[0][j],rings[0][j+1],side,0,-1,0);
            }
        }
        float[] cylPoint(int axis,float x,float y,float z,float along,float r,double a) {
            float u=r*(float)Math.cos(a),v=r*(float)Math.sin(a);
            if(axis==0) return new float[]{x+along,y+u,z+v};
            if(axis==2) return new float[]{x+u,y+v,z+along};
            return new float[]{x+u,y+along,z+v};
        }
        void cylinder(int axis,float x,float y,float z,float radius,float height,int segments,int side,int cap) {
            float half=height*.5f;
            for(int j=0;j<segments;j++) {
                double a=j*Math.PI*2/segments,b=(j+1)*Math.PI*2/segments;
                float[] p=cylPoint(axis,x,y,z,-half,radius,a);
                float[] q=cylPoint(axis,x,y,z,-half,radius,b);
                float[] r=cylPoint(axis,x,y,z,half,radius,b);
                float[] s=cylPoint(axis,x,y,z,half,radius,a);
                float hx=(p[0]+q[0]+r[0]+s[0])/4-x,hy=(p[1]+q[1]+r[1]+s[1])/4-y,hz=(p[2]+q[2]+r[2]+s[2])/4-z;
                quad(p,q,r,s,side,hx,hy,hz);
                float[] c1=cylPoint(axis,x,y,z,-half,0,0),c2=cylPoint(axis,x,y,z,half,0,0);
                tri(c1,p,q,cap,c1[0]-x,c1[1]-y,c1[2]-z);
                tri(c2,r,s,cap,c2[0]-x,c2[1]-y,c2[2]-z);
            }
        }
        void rotateY90() {
            for(int i=0;i<n;i+=9) {
                float x=a[i]; a[i]=-a[i+2];a[i+2]=x;
                x=a[i+3];a[i+3]=-a[i+5];a[i+5]=x;
            }
        }
    }
}
