package com.bruno.smash;

/** Original procedural material and mobile lighting pipeline. No runtime asset downloads. */
final class ArenaLighting {
    static final int MAP_SIZE=128;
    private ArenaLighting() {}
    static final String VERTEX =
        "precision mediump float;\n"+
        "attribute vec3 aPosition; attribute vec3 aNormal; attribute vec3 aColor;\n"+
        "uniform vec4 uCamera; uniform vec2 uResolution; uniform vec3 uOffset;\n"+
        "uniform float uMirror; uniform vec2 uRotation; uniform vec2 uPitch; uniform vec3 uScale; uniform vec4 uTint;\n"+
        "varying vec4 vColor; varying vec3 vWorld,vNormal,vTangent; varying vec2 vTex; varying vec3 vLocal;\n"+
        "vec3 turn(vec3 v){float c=uRotation.x,s=uRotation.y,cp=uPitch.x,sp=uPitch.y;vec3 q=vec3(cp*v.x-sp*v.y,sp*v.x+cp*v.y,v.z);return vec3(c*q.x-s*q.z,q.y,s*q.x+c*q.z);}\n"+
        "void main(){\n"+
        " vec3 p=turn(aPosition*uScale)+uOffset;\n"+
        " vec3 reference=abs(aNormal.y)>.86?vec3(0.,0.,1.):vec3(0.,1.,0.);\n"+
        " vec3 t=normalize(cross(reference,aNormal)),b=cross(aNormal,t);\n"+
        " vTex=vec2(dot(aPosition,t),dot(aPosition,b))*.0125;\n"+
        " vNormal=normalize(turn(aNormal));vTangent=normalize(turn(t));vWorld=p;\n"+
        " vLocal=aPosition;vColor=vec4(aColor*uTint.rgb,uTint.a);\n"+
        " p.y*=uMirror;\n"+
        " vec2 world=vec2(p.x+p.y*.20,p.z-p.y*.48);\n"+
        " vec2 screen=world*uCamera.x+uCamera.yz;\n"+
        " vec2 clip=screen/uResolution*2.-1.;\n"+
        " gl_Position=vec4(clip.x,-clip.y,clamp(-(p.y+p.z*.48-p.x*.20)/1500.,-.98,.98),1.);\n"+
        "}\n";
    static final String FRAGMENT =
        "precision mediump float;\n"+
        "varying vec4 vColor; varying vec3 vWorld,vNormal,vTangent; varying vec2 vTex; varying vec3 vLocal;\n"+
        "uniform sampler2D uSurface,uReflection; uniform float uMode,uEncoded,uReflectEnabled; uniform vec2 uViewportInv;\n"+
        "const vec3 sun=vec3(-.738,.452,-.502);\n"+
        "const vec3 viewDir=vec3(-.175,.875,.448);\n"+
        "vec3 aces(vec3 x){\n"+
        " return clamp((x*(2.51*x+.03))/(x*(2.43*x+.59)+.14),0.,1.);\n"+
        "}\n"+
        "vec3 displayColor(vec3 x){return pow(aces(x),vec3(.4545));}\n"+
        "void main(){\n"+
        " if(uMode>1.5){float d=length(vLocal.xz);float s=1.-smoothstep(.05,1.,d);s=s*s;gl_FragColor=vec4(0.,0.,0.,s*vColor.a);return;}\n"+
        " vec4 tex=texture2D(uSurface,vTex);\n"+
        " vec3 n=normalize(vNormal),t=normalize(vTangent),b=normalize(cross(n,t));\n"+
        " vec2 bump=(tex.rg*2.-1.)*(uMode<.5?.14:.34);\n"+
        " n=normalize(n+t*bump.x+b*bump.y);\n"+
        " vec3 base=max(vColor.rgb,vec3(.004));base*=base;\n"+
        " float highest=max(max(vColor.r,vColor.g),vColor.b);\n"+
        " float lowest=min(min(vColor.r,vColor.g),vColor.b);\n"+
        " float chroma=highest-lowest;\n"+
        " float metal=mix(.22,.76,1.-smoothstep(.12,.55,chroma))*smoothstep(.095,.38,highest);\n"+
        " float rough=clamp(mix(.34,.79,tex.b)+(uMode<.5?.12:0.)+(.20*(1.-smoothstep(.10,.34,highest))),.24,.92);\n"+
        " base*=mix(.65,1.30,tex.a);\n"+
        " float rimDist=min(min(vWorld.x-52.,1548.-vWorld.x),min(vWorld.z-52.,948.-vWorld.z));\n"+
        " float wallAO=mix(.72,1.,smoothstep(0.,95.,rimDist));\n"+
        " float crevice= uMode<.5?wallAO:mix(.48,1.,smoothstep(0.,42.,vLocal.y+8.));\n"+
        " float ao=clamp(crevice*mix(.80,1.,tex.a),.32,1.);\n"+
        " float nl=max(dot(n,sun),0.);\n"+
        " float nv=max(dot(n,viewDir),.025);\n"+
        " vec3 h=normalize(sun+viewDir);\n"+
        " float nh=max(dot(n,h),0.);\n"+
        " float a=rough*rough, a2=a*a;\n"+
        " float den=nh*nh*(a2-1.)+1.;\n"+
        " float D=a2/(3.14159*den*den+.004);\n"+
        " float k=(rough+1.)*(rough+1.)*.125;\n"+
        " float G=nv/(nv*(1.-k)+k)*nl/(nl*(1.-k)+k+.001);\n"+
        " vec3 f0=mix(vec3(.04),base,metal);\n"+
        " float hv=max(dot(h,viewDir),0.);\n"+
        " vec3 F=f0+(1.-f0)*pow(1.-hv,5.);\n"+
        " vec3 spec=D*G*F/(4.*nv*nl+.02);\n"+
        " // Warm low sun and cool hemispheric sky fill.\n"+
        " vec3 warm=vec3(2.85,1.38,.55), sky=vec3(.36,.60,.87);\n"+
        " warm*=mix(1.24,.75,smoothstep(160.,1600.,vWorld.x+vWorld.z*.32));\n"+
        " vec3 col=base*(1.-metal*.55)*(warm*nl+sky*(.35+.55*max(n.y,0.))*ao);\n"+
        " col+=spec*warm*nl*.70;\n"+
        " // Procedural reflected studio/sky environment: rough surfaces spread the highlight.\n"+
        " vec3 rr=reflect(-viewDir,n);\n"+
        " float horizon=exp(-abs(rr.y)*mix(2.4,7.,1.-rough));\n"+
        " float sunRef=pow(max(dot(rr,sun),0.),mix(5.,50.,1.-rough));\n"+
        " vec3 reflected=mix(vec3(.09,.14,.23),vec3(.43,.65,.98),smoothstep(-.3,.85,rr.y));\n"+
        " reflected+=vec3(.76,.39,.11)*horizon+vec3(3.,1.55,.47)*sunRef;\n"+
        " vec3 fres=f0+(1.-f0)*pow(1.-nv,5.);\n"+
        " col+=reflected*fres*mix(.95,.34,rough)*ao;\n"+
        " // Thin painted, polymer and luminous inserts: wrapped transmission approximation.\n"+
        " float polymer=smoothstep(.27,.65,chroma)*(1.-metal);\n"+
        " float wrap=max(0.,(dot(n,sun)+.42)/1.42)-nl;\n"+
        " float back=pow(max(dot(viewDir,-sun+ n*.38),0.),2.);\n"+
        " col+=base*warm*polymer*(wrap*.27+back*.065);\n"+
        " float blueLamp=smoothstep(.52,.86,vColor.b)*smoothstep(.45,.86,vColor.g)*smoothstep(.04,.20,vColor.b-vColor.r);\n"+
        " float orangeLamp=smoothstep(.88,1.,vColor.r)*smoothstep(.45,.70,vColor.g)*(1.-smoothstep(.19,.47,vColor.b));\n"+
        " float whiteLamp=smoothstep(.72,.96,lowest)*smoothstep(.84,.98,highest);\n"+
        " col+=base*(1.85*blueLamp+1.0*orangeLamp+1.1*whiteLamp);\n"+
        " // Planar reflection of actual nearby objects, rendered into a small offscreen target.\n"+
        " if(uReflectEnabled>.5 && uMode<.5 && vWorld.y<1.){\n"+
        "  vec4 refl=texture2D(uReflection,gl_FragCoord.xy*uViewportInv);\n"+
        "  col=mix(col,refl.rgb*4.,refl.a*(1.-rough)*.68);\n"+
        " }\n"+
        " col*=mix(.78,1.,ao);\n"+
        " // Analytic exponential-height volume integral along the orthographic viewing ray.\n"+
        " float density=exp(-max(0.,vWorld.y)/115.);\n"+
        " float shaft=.5+.5*sin((vWorld.x-vWorld.z*.61)/166.);\n"+
        " shaft*=mix(1.,.48,smoothstep(250.,1750.,vWorld.x+vWorld.z*.15));\n"+
        " float haze=(1.-exp(-.105*density*(.75+.85*shaft)));\n"+
        " vec3 air=mix(vec3(.10,.18,.27),vec3(.57,.32,.13),shaft*.72);\n"+
        " col=mix(col,air,haze);\n"+
        " // Exposure stored in 8-bit scene target over [0,4]; fallback tonemaps directly.\n"+
        " gl_FragColor=vec4(uEncoded>.5?clamp(col*.25,0.,1.):displayColor(col),vColor.a);\n"+
        "}\n";
    static final String QUAD =
        "precision mediump float;\n"+
        "attribute vec2 aQuad;\n"+
        "varying vec2 vUV;\n"+
        "void main(){vUV=aQuad*.5+.5;gl_Position=vec4(aQuad,0.,1.);}\n";
    static final String BRIGHT =
        "precision mediump float;\n"+
        "varying vec2 vUV;\n"+
        "uniform sampler2D uScene;uniform vec2 uTexel;\n"+
        "void main(){\n"+
        " vec3 c=(texture2D(uScene,vUV+uTexel*vec2(-1.,-1.)).rgb+texture2D(uScene,vUV+uTexel*vec2(1.,-1.)).rgb+texture2D(uScene,vUV+uTexel*vec2(-1.,1.)).rgb+texture2D(uScene,vUV+uTexel).rgb)*.25;\n"+
        " float l=max(max(c.r,c.g),c.b);\n"+
        " float w=smoothstep(.16,.48,l);\n"+
        " gl_FragColor=vec4(c*w,1.);\n"+
        "}\n";
    static final String BLUR =
        "precision mediump float;\n"+
        "varying vec2 vUV;\n"+
        "uniform sampler2D uScene;uniform vec2 uTexel;\n"+
        "void main(){\n"+
        " vec3 c=texture2D(uScene,vUV).rgb*.227027;\n"+
        " c+=(texture2D(uScene,vUV+uTexel*1.384615).rgb+texture2D(uScene,vUV-uTexel*1.384615).rgb)*.316216;\n"+
        " c+=(texture2D(uScene,vUV+uTexel*3.230769).rgb+texture2D(uScene,vUV-uTexel*3.230769).rgb)*.070270;\n"+
        " gl_FragColor=vec4(c,1.);\n"+
        "}\n";
    static final String COMPOSITE =
        "precision mediump float;\n"+
        "varying vec2 vUV;\n"+
        "uniform sampler2D uScene,uBloom;\n"+
        "uniform vec4 uMotion[4];\n"+
        "uniform vec2 uAspect;\n"+
        "vec3 aces(vec3 x){return clamp((x*(2.51*x+.03))/(x*(2.43*x+.59)+.14),0.,1.);}\n"+
        "void main(){\n"+
        " float best=0.;vec2 travel=vec2(0.);\n"+
        " for(int i=0;i<4;i++){\n"+
        "  vec4 m=uMotion[i];float d=length((vUV-m.xy)*uAspect);\n"+
        "  float weight=(1.-smoothstep(.034,.083,d))*step(.0004,length(m.zw));\n"+
        "  if(weight>best){best=weight;travel=m.zw;}\n"+
        " }\n"+
        " vec3 c=texture2D(uScene,vUV).rgb;\n"+
        " if(best>.001){\n"+
        "  vec3 motion=texture2D(uScene,vUV+travel*.36).rgb*.26+texture2D(uScene,vUV+travel*.78).rgb*.15+c*.59;\n"+
        "  c=mix(c,motion,best);\n"+
        " }\n"+
        " c=c*4.+texture2D(uBloom,vUV).rgb*1.28;\n"+
        " // Gentle lens falloff after tone mapping. No HUD blur: Canvas is a separate layer.\n"+
        " float vignette=1.-.105*dot((vUV-.5)*1.4,(vUV-.5)*1.4);\n"+
        " gl_FragColor=vec4(pow(aces(c),vec3(.4545))*vignette,1.);\n"+
        "}\n";

    private static double height(int x,int y) {
        double u=2*Math.PI*(x&127)/128.,v=2*Math.PI*(y&127)/128.;
        return .36*Math.sin(3*u+2*v)+.17*Math.sin(17*u+3*v)+.11*Math.sin(29*u-7*v)
             +.09*Math.sin(5*u+31*v)+.09*Math.cos(41*u+13*v);
    }
    private static int channel(double x){return (int)Math.round(Math.max(0,Math.min(1,x))*255);}
    /** RG: actual tangent-space normal map X/Y; B: roughness; A: brushed albedo. Seamless repeat. */
    static byte[] surfaceMap(){
        byte[] px=new byte[MAP_SIZE*MAP_SIZE*4];
        for(int y=0;y<MAP_SIZE;y++)for(int x=0;x<MAP_SIZE;x++){
            int i=(y*MAP_SIZE+x)*4;
            double u=2*Math.PI*x/MAP_SIZE,v=2*Math.PI*y/MAP_SIZE;
            double dx=(height(x+1,y)-height(x-1,y))*1.6;
            double dy=(height(x,y+1)-height(x,y-1))*1.6;
            double len=Math.sqrt(1+dx*dx+dy*dy);
            double brushed=.5+.25*Math.sin(21*v+2*Math.sin(3*u))+.14*Math.sin(9*u+5*v);
            double weather=.5+.26*Math.sin(2*u+3*v)+.12*Math.sin(7*u-6*v);
            px[i]=(byte)channel(.5-.5*dx/len);px[i+1]=(byte)channel(.5-.5*dy/len);
            px[i+2]=(byte)channel(.20+.65*weather);px[i+3]=(byte)channel(.35+.45*brushed+.20*weather);
        }
        return px;
    }
}
