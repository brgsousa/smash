package com.bruno.smash;

import android.content.Context;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.util.Log;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** A minimal on-device GPU renderer: indexed game simulation stays intact.
 *  One uploaded static mesh for the stadium; reusable meshes and depth testing
 *  for moving 3-D objects. No texture loads, shadow map, or heap allocations
 *  in the render loop. The normal Canvas HUD is composed above the surface.
 */
final class ArenaGL extends GLSurfaceView {
    private final Engine engine = new Engine();
    ArenaGL(Context context) {
        super(context);
        setEGLContextClientVersion(2);
        setEGLConfigChooser(8,8,8,8,16,0);
        setPreserveEGLContextOnPause(true);
        setRenderer(engine);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }
    boolean submit(ArenaScene frame) {
        engine.scene=frame;
        requestRender();
        return engine.ready;
    }
    private static final String VERTEX =
        "attribute vec3 aPosition; attribute vec3 aNormal; attribute vec3 aColor;\n"+
        "uniform vec4 uCamera; uniform vec2 uResolution; uniform vec3 uOffset;\n"+
        "uniform vec2 uRotation; uniform vec2 uPitch; uniform vec3 uScale; uniform vec4 uTint;\n"+
        "varying vec4 vColor;\n"+
        "void main(){ vec3 v=aPosition*uScale; float c=uRotation.x; float s=uRotation.y;\n"+
        "float cp=uPitch.x; float sp=uPitch.y; v=vec3(cp*v.x-sp*v.y,sp*v.x+cp*v.y,v.z);\n"+
        "vec3 pn=vec3(cp*aNormal.x-sp*aNormal.y,sp*aNormal.x+cp*aNormal.y,aNormal.z);\n"+
        "vec3 p=vec3(c*v.x-s*v.z,v.y,s*v.x+c*v.z)+uOffset;\n"+
        "vec3 n=normalize(vec3(c*pn.x-s*pn.z,pn.y,s*pn.x+c*pn.z));\n"+
        "vec3 light=normalize(vec3(-0.50,1.0,-0.65));\n"+
        "float diffuse=max(0.0,dot(n,light)); float ambient=0.42;\n"+
        "float spec=pow(max(0.0,dot(n,normalize(light+vec3(0.0,1.0,0.45)))),16.0)*0.11;\n"+
        "vec3 base=aColor*uTint.rgb; vec3 col=base*(ambient+0.63*diffuse)+spec*step(0.06,dot(base,vec3(0.33)));\n"+
        "vColor=vec4(clamp(col,0.0,1.0),uTint.a);\n"+
        // Oblique orthographic view keeps the ground plane aligned with the simulation/HUD.
        "vec2 world=vec2(p.x+p.y*0.20,p.z-p.y*0.48);\n"+
        "vec2 screen=world*uCamera.x+uCamera.yz;\n"+
        "vec2 clip=screen/uResolution*2.0-1.0;\n"+
        "gl_Position=vec4(clip.x,-clip.y,clamp(-(p.y+p.z*0.48-p.x*0.20)/1500.0,-0.98,0.98),1.0); }";
    private static final String FRAGMENT =
        "precision mediump float; varying vec4 vColor; void main(){gl_FragColor=vColor;}";

    private static class Mesh {
        final int vbo, count;
        Mesh(float[] data) {
            if(data==null||data.length==0||data.length%27!=0) throw new IllegalArgumentException("mesh inválida");
            count=data.length/9;
            int[] id=new int[1]; GLES20.glGenBuffers(1,id,0);vbo=id[0];
            FloatBuffer b=ByteBuffer.allocateDirect(data.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
            b.put(data).position(0);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,vbo);
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER,data.length*4,b,GLES20.GL_STATIC_DRAW);
        }
    }
    static final class Engine implements Renderer {
        volatile ArenaScene scene;
        volatile boolean ready=false;
        private int program;
        private int pos,norm,color,camera,resolution,offset,rotation,pitch,scales,tint;
        private Mesh stadium,shadow,projectile;
        private final Mesh[][] robots=new Mesh[4][4],wreck=new Mesh[4][4];
        private final Mesh[] obstacles=new Mesh[4],hammers=new Mesh[4],mines=new Mesh[4],pickups=new Mesh[2];
        private int surfaceW=1,surfaceH=1;
        private boolean failed;
        @Override public void onSurfaceCreated(GL10 unused,EGLConfig config) {
            ready=false;failed=false;
            try {
                program=link(VERTEX,FRAGMENT);
                pos=GLES20.glGetAttribLocation(program,"aPosition");norm=GLES20.glGetAttribLocation(program,"aNormal");
                color=GLES20.glGetAttribLocation(program,"aColor");
                camera=u("uCamera");resolution=u("uResolution");offset=u("uOffset");rotation=u("uRotation");pitch=u("uPitch");scales=u("uScale");tint=u("uTint");
                stadium=new Mesh(ArenaModels.arena());shadow=new Mesh(disk());
                projectile=new Mesh(ArenaModels.projectile());
                for(int i=0;i<2;i++) pickups[i]=new Mesh(ArenaModels.powerup(i));
                for(int i=0;i<4;i++){
                    mines[i]=new Mesh(ArenaModels.mine(i)); obstacles[i]=new Mesh(ArenaModels.obstacle(i));hammers[i]=new Mesh(ArenaModels.hammer(i));
                    for(int j=0;j<4;j++){
                        robots[i][j]=new Mesh(ArenaModels.robot(i,j));
                        wreck[i][j]=new Mesh(ArenaModels.wreck(i,j));
                    }
                }
                GLES20.glClearColor(0.018f,0.025f,0.038f,1f);
                GLES20.glEnable(GLES20.GL_DEPTH_TEST);GLES20.glDepthFunc(GLES20.GL_LEQUAL);
                GLES20.glDisable(GLES20.GL_CULL_FACE);
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA,GLES20.GL_ONE_MINUS_SRC_ALPHA);
                if(GLES20.glGetError()!=GLES20.GL_NO_ERROR)throw new IllegalStateException("upload da cena 3D");
                ready=true;
            } catch(Throwable err) { failed=true;Log.e("SMASH-3D","Renderer indisponível; usando modo Canvas",err); }
        }
        private int u(String n){return GLES20.glGetUniformLocation(program,n);}
        @Override public void onSurfaceChanged(GL10 unused,int w,int h) {
            surfaceW=Math.max(1,w);surfaceH=Math.max(1,h);
            GLES20.glViewport(0,0,surfaceW,surfaceH);
        }
        @Override public void onDrawFrame(GL10 unused) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);
            ArenaScene f=scene;if(!ready||failed||f==null)return;
            try {
                GLES20.glUseProgram(program);
                // Canvas and GL surfaces normally have the same dimensions. Normalize to the Canvas size
                // even when the GPU surface is temporarily resized by the Android window manager.
                GLES20.glUniform4f(camera,f.scale,f.offsetX,f.offsetY,0);
                GLES20.glUniform2f(resolution,f.width,f.height);
                GLES20.glEnableVertexAttribArray(pos);GLES20.glEnableVertexAttribArray(norm);GLES20.glEnableVertexAttribArray(color);
                draw(stadium,0,0,0,0,1,1,1,1,1,1,1);
                // inexpensive contact shadows below the objects, no shadow map.
                GLES20.glEnable(GLES20.GL_BLEND);GLES20.glDepthMask(false);
                for(int i=0;i<f.robots.length;i+=9)
                    draw(shadow,f.robots[i],f.robots[i+1],0.8f,0,64,1,50,0,0,0,.42f);
                for(int i=0;i<f.obstacles.length;i+=4)
                    draw(shadow,f.obstacles[i],f.obstacles[i+1],0.8f,0,82,1,65,0,0,0,.22f);
                GLES20.glDepthMask(true);GLES20.glDisable(GLES20.GL_BLEND);
                for(int i=0;i<f.obstacles.length;i+=4){
                    int type=(int)f.obstacles[i+2];float a=type==2?f.time*3.665f:0;
                    float hot=type==3&&f.obstacles[i+3]>0?1.32f:1f;
                    draw(obstacles[type],f.obstacles[i],f.obstacles[i+1],0,a,1,1,1,hot,hot,hot,1);
                }
                for(int i=0;i<f.wrecks.length;i+=6){
                    int type=(int)f.wrecks[i+3],slot=(int)f.wrecks[i+4];
                    float fade=Math.min(1f,Math.max(0f,f.wrecks[i+5]));
                    if(fade<1){GLES20.glEnable(GLES20.GL_BLEND);GLES20.glDepthMask(false);}
                    draw(wreck[type][slot],f.wrecks[i],f.wrecks[i+1],0,f.wrecks[i+2],1,1,1,.70f,.70f,.70f,fade);
                    if(fade<1){GLES20.glDepthMask(true);GLES20.glDisable(GLES20.GL_BLEND);}
                }
                for(int i=0;i<f.mines.length;i+=4){
                    float blink=f.mines[i+3]<=0&&((int)(f.time*4)&1)==0?1.3f:1f;
                    int owner=Math.max(0,Math.min(3,(int)f.mines[i+2]));
                    draw(mines[owner],f.mines[i],f.mines[i+1],0,0,1,1,1,blink,blink,blink,1);
                }
                for(int i=0;i<f.powerups.length;i+=4){
                    int type=Math.max(0,Math.min(1,(int)f.powerups[i+2]));
                    float glow=1.1f+.15f*(float)Math.sin(f.time*6);
                    draw(pickups[type],f.powerups[i],f.powerups[i+1],0,0,1,1,1,glow,glow,glow,1);
                }
                for(int i=0;i<f.robots.length;i+=9){
                    float x=f.robots[i],z=f.robots[i+1],a=f.robots[i+2];
                    int type=(int)f.robots[i+3],slot=(int)f.robots[i+4];
                    float flash=f.robots[i+5]>0?1.6f:1;
                    draw(robots[type][slot],x,z,0,a,1,1,1,flash,flash,flash,1);
                    if(type==1)
                        drawPitched(hammers[slot],x,z,48,a,Game.hammerPitch(f.robots[i+8]),
                            1,1,1,flash,flash,flash,1);
                }
                for(int i=0;i<f.shots.length;i+=4)
                    draw(projectile,f.shots[i],f.shots[i+1],12,f.shots[i+2],1,1,1,1,1,1,1);
                GLES20.glDisableVertexAttribArray(pos);GLES20.glDisableVertexAttribArray(norm);GLES20.glDisableVertexAttribArray(color);
            } catch(Throwable err) { ready=false;failed=true;Log.e("SMASH-3D","Falha ao renderizar",err); }
        }
        private void draw(Mesh m,float x,float z,float y,float angle,float sx,float sy,float sz,
                          float r,float g,float b,float a){
            drawPitched(m,x,z,y,angle,0,sx,sy,sz,r,g,b,a);
        }
        private void drawPitched(Mesh m,float x,float z,float y,float angle,float p,float sx,float sy,float sz,
                                  float r,float g,float b,float a){
            GLES20.glUniform3f(offset,x,y,z);
            GLES20.glUniform2f(pitch,(float)Math.cos(p),(float)Math.sin(p));
            GLES20.glUniform2f(rotation,(float)Math.cos(angle),(float)Math.sin(angle));
            GLES20.glUniform3f(scales,sx,sy,sz);GLES20.glUniform4f(tint,r,g,b,a);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,m.vbo);
            GLES20.glVertexAttribPointer(pos,3,GLES20.GL_FLOAT,false,36,0);
            GLES20.glVertexAttribPointer(norm,3,GLES20.GL_FLOAT,false,36,12);
            GLES20.glVertexAttribPointer(color,3,GLES20.GL_FLOAT,false,36,24);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,m.count);
        }
        private static float[] disk(){
            int n=24;float[] a=new float[n*27];int i=0;
            for(int k=0;k<n;k++){
                for(int j=0;j<3;j++){
                    double ang=2*Math.PI*(k+j-1)/n;
                    a[i++]=j==0?0:(float)Math.cos(ang); a[i++]=0;a[i++]=j==0?0:(float)Math.sin(ang);
                    a[i++]=0;a[i++]=1;a[i++]=0;a[i++]=0;a[i++]=0;a[i++]=0;
                }
            }
            return a;
        }
        private static int shader(int type,String source){
            int s=GLES20.glCreateShader(type);GLES20.glShaderSource(s,source);GLES20.glCompileShader(s);
            int[] ok=new int[1];GLES20.glGetShaderiv(s,GLES20.GL_COMPILE_STATUS,ok,0);
            if(ok[0]==0)throw new IllegalStateException(GLES20.glGetShaderInfoLog(s));return s;
        }
        private static int link(String vs,String fs){
            int v=shader(GLES20.GL_VERTEX_SHADER,vs),f=shader(GLES20.GL_FRAGMENT_SHADER,fs);
            int p=GLES20.glCreateProgram();GLES20.glAttachShader(p,v);GLES20.glAttachShader(p,f);GLES20.glLinkProgram(p);
            int[] ok=new int[1];GLES20.glGetProgramiv(p,GLES20.GL_LINK_STATUS,ok,0);
            GLES20.glDeleteShader(v);GLES20.glDeleteShader(f);
            if(ok[0]==0)throw new IllegalStateException(GLES20.glGetProgramInfoLog(p));return p;
        }
    }
}
