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

/** GLES2 mobile renderer with procedural PBR-style lighting and bounded postprocessing.
 * The simulation and Canvas HUD are unchanged. Graphics fall back gracefully.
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
    /** Requested on the UI thread; resources/program switches stay on the GL thread. */
    void setAdvancedGraphics(boolean advanced) {
        engine.advancedRequested=advanced;
        requestRender();
    }

    // A separate lightweight shader guarantees that texture sampling and the
    // advanced material/fog calculations do not execute in simple mode.
    static final String SIMPLE_FRAGMENT =
        "precision mediump float;\n"+
        "varying vec4 vColor; varying vec3 vNormal, vLocal; uniform float uMode;\n"+
        "void main(){\n"+
        " if(uMode>1.5){float d=length(vLocal.xz);float s=1.-smoothstep(.05,1.,d);gl_FragColor=vec4(0.,0.,0.,s*vColor.a);return;}\n"+
        " vec3 n=normalize(vNormal);\n"+
        " float key=max(dot(n,vec3(-.738,.452,-.502)),0.);\n"+
        " float sky=.46+.18*max(n.y,0.);\n"+
        " vec3 lit=vColor.rgb*(vec3(.93,1.,1.07)*sky+vec3(1.,.92,.81)*key*.60);\n"+
        " gl_FragColor=vec4(clamp(lit,0.,1.),vColor.a);\n"+
        "}\n";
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
    /** Small linear HDR-like target using normalized 8-bit storage (range 0..4).
     * No half-float extensions, so it also works on older ES2 devices. */
    private static final class Target {
        final int w,h,tex,fbo,depth;
        Target(int w,int h,boolean depthNeeded){
            this.w=w;this.h=h;
            int[] id=new int[1];
            GLES20.glGenTextures(1,id,0);tex=id[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,tex);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D,0,GLES20.GL_RGBA,w,h,0,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,null);
            GLES20.glGenFramebuffers(1,id,0);fbo=id[0];
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,fbo);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER,GLES20.GL_COLOR_ATTACHMENT0,GLES20.GL_TEXTURE_2D,tex,0);
            if(depthNeeded){
                GLES20.glGenRenderbuffers(1,id,0);depth=id[0];
                GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER,depth);
                GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER,GLES20.GL_DEPTH_COMPONENT16,w,h);
                GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER,GLES20.GL_DEPTH_ATTACHMENT,GLES20.GL_RENDERBUFFER,depth);
            }else depth=0;
            int status=GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,0);
            if(status!=GLES20.GL_FRAMEBUFFER_COMPLETE){dispose();throw new IllegalStateException("Framebuffer "+status);}
        }
        void bind(){GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,fbo);GLES20.glViewport(0,0,w,h);}
        void dispose(){
            int[] id={tex};GLES20.glDeleteTextures(1,id,0);
            id[0]=fbo;GLES20.glDeleteFramebuffers(1,id,0);
            if(depth!=0){id[0]=depth;GLES20.glDeleteRenderbuffers(1,id,0);}
        }
    }

    private static final class Post {
        final int program,quad,scene,bloom,texel,motion,aspect;
        Post(String fragment){
            program=Engine.link(ArenaLighting.QUAD,fragment);
            quad=GLES20.glGetAttribLocation(program,"aQuad");
            scene=GLES20.glGetUniformLocation(program,"uScene");
            bloom=GLES20.glGetUniformLocation(program,"uBloom");
            texel=GLES20.glGetUniformLocation(program,"uTexel");
            motion=GLES20.glGetUniformLocation(program,"uMotion[0]");
            aspect=GLES20.glGetUniformLocation(program,"uAspect");
        }
    }

    static final class Engine implements Renderer {
        volatile ArenaScene scene;
        volatile boolean ready=false;
        private int program,advancedProgram,simpleProgram;
        volatile boolean advancedRequested=true;
        private boolean advancedActive;
        private int pos,norm,color,camera,resolution,offset,rotation,pitch,scales,tint,mode,encoded,surfaceMap,mirror,reflection,reflectEnabled,viewportInv;
        private int materialTexture,quadVbo;
        private Target sceneTarget,bloomA,bloomB,reflectionTarget;
        private Post bright,blur,composite;
        private boolean postAvailable;
        private final float[] motion=new float[16],lastX=new float[4],lastZ=new float[4];
        private final boolean[] seen=new boolean[4],present=new boolean[4];
        private long priorFrame;
        private int qualityTier,slowFrames,fastFrames;
        private static final int[] MAX_SIDE={1280,1024,768,640};
        private Mesh stadium,shadow,projectile;
        private final Mesh[][] robots=new Mesh[4][4],wreck=new Mesh[4][4];
        private final Mesh[] obstacles=new Mesh[4],hammers=new Mesh[4],mines=new Mesh[4],pickups=new Mesh[2];
        private int surfaceW=1,surfaceH=1;
        private boolean failed;
        @Override public void onSurfaceCreated(GL10 unused,EGLConfig config) {
            ready=false;failed=false;postAvailable=false;
            sceneTarget=bloomA=bloomB=reflectionTarget=null;priorFrame=0;qualityTier=0;slowFrames=fastFrames=0;
            java.util.Arrays.fill(seen,false);
            try {
                simpleProgram=link(ArenaLighting.VERTEX,SIMPLE_FRAGMENT);
                advancedProgram=0;
                try{
                    advancedProgram=link(ArenaLighting.VERTEX,ArenaLighting.FRAGMENT);
                    materialTexture=createSurfaceMap();
                }catch(Throwable shaderError){
                    advancedProgram=0;
                    Log.w("SMASH-3D","Materiais avançados indisponíveis; modo simples",shaderError);
                    for(int e=0;e<8&&GLES20.glGetError()!=GLES20.GL_NO_ERROR;e++){}
                }
                advancedActive=advancedRequested&&advancedProgram!=0;
                selectProgram(advancedActive?advancedProgram:simpleProgram);
                if(advancedProgram!=0)try {
                    bright=new Post(ArenaLighting.BRIGHT);blur=new Post(ArenaLighting.BLUR);composite=new Post(ArenaLighting.COMPOSITE);
                    int[] id=new int[1];GLES20.glGenBuffers(1,id,0);quadVbo=id[0];
                    FloatBuffer q=ByteBuffer.allocateDirect(8*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
                    q.put(new float[]{-1,-1,1,-1,-1,1,1,1}).position(0);
                    GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,quadVbo);
                    GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER,32,q,GLES20.GL_STATIC_DRAW);
                    postAvailable=true;
                }catch(Throwable postError){ Log.w("SMASH-3D","Pós-processamento indisponível; iluminação direta",postError);for(int e=0;e<8&&GLES20.glGetError()!=GLES20.GL_NO_ERROR;e++){} }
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
        private void selectProgram(int next){
            program=next;
            pos=GLES20.glGetAttribLocation(program,"aPosition");norm=GLES20.glGetAttribLocation(program,"aNormal");
            color=GLES20.glGetAttribLocation(program,"aColor");
            camera=u("uCamera");resolution=u("uResolution");offset=u("uOffset");rotation=u("uRotation");pitch=u("uPitch");scales=u("uScale");tint=u("uTint");
            mode=u("uMode");encoded=u("uEncoded");surfaceMap=u("uSurface");mirror=u("uMirror");reflection=u("uReflection");reflectEnabled=u("uReflectEnabled");viewportInv=u("uViewportInv");
        }
        private void applyGraphicsMode(){
            boolean desired=advancedRequested&&advancedProgram!=0;
            if(desired==advancedActive)return;
            advancedActive=desired;
            selectProgram(advancedActive?advancedProgram:simpleProgram);
            // Re-entering advanced mode starts without stale blur motion and
            // reinitializes adaptive resolution after a pause or mode change.
            priorFrame=0;qualityTier=0;slowFrames=fastFrames=0;
            java.util.Arrays.fill(seen,false);
            if(advancedActive&&postAvailable) resizeTargets();
            else releaseTargets();
        }
        @Override public void onSurfaceChanged(GL10 unused,int w,int h) {
            surfaceW=Math.max(1,w);surfaceH=Math.max(1,h);
            GLES20.glViewport(0,0,surfaceW,surfaceH);
            if(advancedActive&&postAvailable) resizeTargets();
        }
        private int createSurfaceMap(){
            int[] id=new int[1];GLES20.glGenTextures(1,id,0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,id[0]);
            byte[] bytes=ArenaLighting.surfaceMap();
            ByteBuffer data=ByteBuffer.allocateDirect(bytes.length);data.put(bytes).position(0);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D,0,GLES20.GL_RGBA,ArenaLighting.MAP_SIZE,ArenaLighting.MAP_SIZE,0,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,data);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR_MIPMAP_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_REPEAT);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_REPEAT);
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
            return id[0];
        }
        private void releaseTargets(){
            if(sceneTarget!=null)sceneTarget.dispose();
            if(bloomA!=null)bloomA.dispose();
            if(bloomB!=null)bloomB.dispose();
            if(reflectionTarget!=null)reflectionTarget.dispose();
            sceneTarget=bloomA=bloomB=reflectionTarget=null;
        }
        private void resizeTargets(){
            releaseTargets();
            float k=Math.min(1f,(float)MAX_SIDE[qualityTier]/Math.max(surfaceW,surfaceH));
            int w=Math.max(1,Math.round(surfaceW*k)),h=Math.max(1,Math.round(surfaceH*k));
            try {
                sceneTarget=new Target(w,h,true);
                bloomA=new Target(Math.max(1,w/4),Math.max(1,h/4),false);
                bloomB=new Target(bloomA.w,bloomA.h,false);
                // Planar reflections are low resolution intentionally: brushed steel is rough.
                reflectionTarget=new Target(Math.max(1,w/3),Math.max(1,h/3),true);
            }catch(Throwable err){
                releaseTargets();postAvailable=false;
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,0);
                GLES20.glViewport(0,0,surfaceW,surfaceH);
                Log.w("SMASH-3D","Sem memória para pós-processamento; iluminação direta",err);
                for(int e=0;e<8&&GLES20.glGetError()!=GLES20.GL_NO_ERROR;e++){}
            }
        }
        private void adjustQuality(){
            long now=System.nanoTime();
            if(priorFrame!=0){
                double ms=(now-priorFrame)*1e-6;
                if(ms>24&&ms<500){slowFrames++;fastFrames=0;}
                else if(ms<18.5){fastFrames++;slowFrames=Math.max(0,slowFrames-1);}
                else {slowFrames=Math.max(0,slowFrames-1);fastFrames=0;}
                if(slowFrames>75&&qualityTier<MAX_SIDE.length-1){qualityTier++;slowFrames=fastFrames=0;resizeTargets();}
                else if(fastFrames>300&&qualityTier>0){qualityTier--;slowFrames=fastFrames=0;resizeTargets();}
            }
            priorFrame=now;
        }
        private void trackMotion(ArenaScene f){
            java.util.Arrays.fill(present,false);
            java.util.Arrays.fill(motion,0f);
            for(int i=0;i<f.robots.length;i+=9){
                int slot=(int)f.robots[i+4];if(slot<0||slot>3)continue;
                float x=f.robots[i],z=f.robots[i+1];int m=slot*4;
                present[slot]=true;
                motion[m]=(x*f.scale+f.offsetX)/f.width;
                motion[m+1]=1-(z*f.scale+f.offsetY-18*f.scale)/f.height;
                if(seen[slot]){
                    float dx=x-lastX[slot],dz=z-lastZ[slot];
                    // Never smear the teleport or a respawn across the whole arena.
                    if(dx*dx+dz*dz<75*75){
                        motion[m+2]=Math.max(-.021f,Math.min(.021f,dx*f.scale/f.width*2.4f));
                        motion[m+3]=Math.max(-.036f,Math.min(.036f,-dz*f.scale/f.height*2.4f));
                    }
                }
                lastX[slot]=x;lastZ[slot]=z;
            }
            System.arraycopy(present,0,seen,0,4);
        }
        private void quad(Post p,int source,int second,float sx,float sy,ArenaScene f){
            GLES20.glUseProgram(p.program);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,source);GLES20.glUniform1i(p.scene,0);
            if(p.bloom>=0){GLES20.glActiveTexture(GLES20.GL_TEXTURE1);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,second);GLES20.glUniform1i(p.bloom,1);}
            if(p.texel>=0)GLES20.glUniform2f(p.texel,sx,sy);
            if(p.motion>=0)GLES20.glUniform4fv(p.motion,4,motion,0);
            if(p.aspect>=0)GLES20.glUniform2f(p.aspect,(float)f.width/f.height,1f);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER,quadVbo);
            GLES20.glEnableVertexAttribArray(p.quad);GLES20.glVertexAttribPointer(p.quad,2,GLES20.GL_FLOAT,false,8,0);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);GLES20.glDisableVertexAttribArray(p.quad);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        }
        private void drawReflections(ArenaScene f){
            reflectionTarget.bind();
            GLES20.glClearColor(0,0,0,0);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);GLES20.glDepthMask(true);GLES20.glDisable(GLES20.GL_BLEND);
            GLES20.glUseProgram(program);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,materialTexture);
            GLES20.glUniform1i(surfaceMap,0);GLES20.glUniform1f(encoded,1f);GLES20.glUniform1f(mode,1);
            GLES20.glUniform1f(mirror,-1f);GLES20.glUniform1f(reflectEnabled,0f);
            // Do not leave the reflection target bound for sampling while rendering it.
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,0);
            GLES20.glUniform1i(reflection,1);GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glUniform4f(camera,f.scale,f.offsetX,f.offsetY,0);GLES20.glUniform2f(resolution,f.width,f.height);
            GLES20.glEnableVertexAttribArray(pos);GLES20.glEnableVertexAttribArray(norm);GLES20.glEnableVertexAttribArray(color);
            for(int i=0;i<f.obstacles.length;i+=4){
                int type=(int)f.obstacles[i+2];
                draw(obstacles[type],f.obstacles[i],f.obstacles[i+1],0,type==2?f.time*3.665f:0,1,1,1,1,1,1,1);
            }
            for(int i=0;i<f.robots.length;i+=9){
                int type=(int)f.robots[i+3],slot=(int)f.robots[i+4];
                float x=f.robots[i],z=f.robots[i+1],ang=f.robots[i+2];
                draw(robots[type][slot],x,z,0,ang,1,1,1,1,1,1,1);
                if(type==1)drawPitched(hammers[slot],x,z,48,ang,Game.hammerPitch(f.robots[i+8]),1,1,1,1,1,1,1);
            }
            GLES20.glDisableVertexAttribArray(pos);GLES20.glDisableVertexAttribArray(norm);GLES20.glDisableVertexAttribArray(color);
        }
        private void finishPost(ArenaScene f){
            GLES20.glDisable(GLES20.GL_DEPTH_TEST);GLES20.glDisable(GLES20.GL_BLEND);
            bloomA.bind();quad(bright,sceneTarget.tex,0,1f/sceneTarget.w,1f/sceneTarget.h,f);
            bloomB.bind();quad(blur,bloomA.tex,0,1f/bloomA.w,0,f);
            bloomA.bind();quad(blur,bloomB.tex,0,0,1f/bloomB.h,f);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,0);GLES20.glViewport(0,0,surfaceW,surfaceH);
            quad(composite,sceneTarget.tex,bloomA.tex,0,0,f);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        }
        @Override public void onDrawFrame(GL10 unused) {
            ArenaScene f=scene;
            if(!ready||failed){GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);return;}
            try {
                applyGraphicsMode();
                if(f==null){GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);return;}
                if(advancedActive&&postAvailable)adjustQuality();
                boolean post=advancedActive&&postAvailable&&sceneTarget!=null;
                if(post)trackMotion(f);
                if(post && reflectionTarget!=null) drawReflections(f);
                if(post)sceneTarget.bind();else{GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,0);GLES20.glViewport(0,0,surfaceW,surfaceH);}
                GLES20.glClearColor(post?.0025f:.045f,post?.004f:.065f,post?.007f:.095f,1f);
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);
                GLES20.glUseProgram(program);
                if(advancedActive){
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,materialTexture);
                    GLES20.glUniform1i(surfaceMap,0);GLES20.glUniform1f(encoded,post?1f:0f);
                }
                GLES20.glUniform1f(mode,0);
                GLES20.glUniform1f(mirror,1f);
                GLES20.glUniform1f(reflectEnabled,post&&reflectionTarget!=null?1f:0f);
                if(post&&reflectionTarget!=null){
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE1);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,reflectionTarget.tex);
                    GLES20.glUniform1i(reflection,1);GLES20.glUniform2f(viewportInv,1f/sceneTarget.w,1f/sceneTarget.h);
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                }
                // Canvas and GL surfaces normally have the same dimensions. Normalize to the Canvas size
                // even when the GPU surface is temporarily resized by the Android window manager.
                GLES20.glUniform4f(camera,f.scale,f.offsetX,f.offsetY,0);
                GLES20.glUniform2f(resolution,f.width,f.height);
                GLES20.glEnableVertexAttribArray(pos);GLES20.glEnableVertexAttribArray(norm);GLES20.glEnableVertexAttribArray(color);
                draw(stadium,0,0,0,0,1,1,1,1,1,1,1);
                GLES20.glUniform1f(reflectEnabled,0f);
                // Directional area-light penumbra + tight ambient contact shadows.
                GLES20.glUniform1f(mode,2);
                GLES20.glEnable(GLES20.GL_BLEND);GLES20.glDepthMask(false);
                for(int i=0;i<f.robots.length;i+=9){
                    if(advancedActive)draw(shadow,f.robots[i]+38,f.robots[i+1]+26,1.05f,.58f,108,1,57,0,0,0,.58f);
                    draw(shadow,f.robots[i],f.robots[i+1],1.1f,0,69,1,57,0,0,0,.78f);
                }
                for(int i=0;i<f.obstacles.length;i+=4){
                    if(advancedActive)draw(shadow,f.obstacles[i]+31,f.obstacles[i+1]+21,1.05f,.58f,119,1,73,0,0,0,.42f);
                    draw(shadow,f.obstacles[i],f.obstacles[i+1],1.1f,0,92,1,78,0,0,0,.56f);
                }
                GLES20.glDepthMask(true);GLES20.glDisable(GLES20.GL_BLEND);
                GLES20.glUniform1f(mode,1);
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
                if(post)try{finishPost(f);}catch(RuntimeException postError){
                    Log.w("SMASH-3D","Falha no pós-processamento; iluminação direta",postError);
                    releaseTargets();postAvailable=false;
                    GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,0);GLES20.glViewport(0,0,surfaceW,surfaceH);
                    GLES20.glEnable(GLES20.GL_DEPTH_TEST);GLES20.glDepthMask(true);
                    for(int e=0;e<8&&GLES20.glGetError()!=GLES20.GL_NO_ERROR;e++){}
                }
                if(GLES20.glGetError()!=GLES20.GL_NO_ERROR){
                    if(post){releaseTargets();postAvailable=false;GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,0);GLES20.glViewport(0,0,surfaceW,surfaceH);}
                    else throw new IllegalStateException("Falha de desenho GLES2");
                }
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
