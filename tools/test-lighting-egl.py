import ctypes as C, os, re, ast, time, math
import numpy as np
from PIL import Image
os.environ['EGL_PLATFORM']='surfaceless'
os.environ['LIBGL_ALWAYS_SOFTWARE']='1'
egl=C.CDLL('libEGL.so.1'); gl=C.CDLL('libGLESv2.so.2')
I=C.c_int; U=C.c_uint; V=C.c_void_p; F=C.c_float; B=C.c_char_p
def bind(lib,name,restype,*args):
 f=getattr(lib,name);f.restype=restype;f.argtypes=args;return f
getDisplay=bind(egl,'eglGetDisplay',V,V)
init=bind(egl,'eglInitialize',I,V,C.POINTER(I),C.POINTER(I))
choose=bind(egl,'eglChooseConfig',I,V,C.POINTER(I),C.POINTER(V),I,C.POINTER(I))
surface=bind(egl,'eglCreatePbufferSurface',V,V,V,C.POINTER(I))
context=bind(egl,'eglCreateContext',V,V,V,V,C.POINTER(I))
make=bind(egl,'eglMakeCurrent',I,V,V,V,V)
d=getDisplay(None); major=I(); minor=I(); assert init(d,C.byref(major),C.byref(minor))
cfg=V();n=I();attrs=(I*15)(0x3033,1,0x3040,4,0x3024,8,0x3023,8,0x3022,8,0x3021,8,0x3025,16,0x3038)
assert choose(d,attrs,C.byref(cfg),1,C.byref(n)) and n.value
W=int(os.environ.get("SMASH_TEST_WIDTH","1280"));H=round(W*9/16)
s=surface(d,cfg,(I*5)(0x3057,W,0x3056,H,0x3038)); ctx=context(d,cfg,None,(I*3)(0x3098,2,0x3038)); assert s and ctx and make(d,s,s,ctx)
funcs={}
def g(name,ret,*args):
 if name not in funcs: funcs[name]=bind(gl,name,ret,*args)
 return funcs[name]
import sys
from pathlib import Path
assets=Path(sys.argv[1]) if len(sys.argv)>1 else Path('/tmp/smash-lighting/assets')
out=Path(sys.argv[2]) if len(sys.argv)>2 else Path('build/lighting-tests')
out.mkdir(parents=True,exist_ok=True)
src=open('app/src/main/java/com/bruno/smash/ArenaLighting.java').read()
def getshader(label):
 text=src.split('String '+label+' =',1)[1].split('";',1)[0]+'"'
 return ''.join(ast.literal_eval(q) for q in re.findall(r'"(?:[^"\\]|\\.)*"',text))
def shader(t,text):
 a=g('glCreateShader',U,U)(t);p=B(text.encode());g('glShaderSource',None,U,I,C.POINTER(B),C.POINTER(I))(a,1,C.byref(p),None)
 g('glCompileShader',None,U)(a);ok=I();g('glGetShaderiv',None,U,U,C.POINTER(I))(a,0x8b81,C.byref(ok))
 log=C.create_string_buffer(4096);g('glGetShaderInfoLog',None,U,I,C.POINTER(I),V)(a,4096,None,log);assert ok.value,log.value
 return a
def program(vs,fs):
 p=g('glCreateProgram',U)()
 for k in [shader(0x8b31,getshader(vs)),shader(0x8b30,getshader(fs))]:g('glAttachShader',None,U,U)(p,k)
 g('glLinkProgram',None,U)(p);ok=I();g('glGetProgramiv',None,U,U,C.POINTER(I))(p,0x8b82,C.byref(ok))
 log=C.create_string_buffer(4096);g('glGetProgramInfoLog',None,U,I,C.POINTER(I),V)(p,4096,None,log);assert ok.value,log.value
 return p
main=program('VERTEX','FRAGMENT');bright=program('QUAD','BRIGHT');blur=program('QUAD','BLUR');composite=program('QUAD','COMPOSITE')
use=g('glUseProgram',None,U); u=lambda p,n:g('glGetUniformLocation',I,U,B)(p,n.encode())
a=lambda p,n:g('glGetAttribLocation',I,U,B)(p,n.encode())
u1=g('glUniform1f',None,I,F);ui=g('glUniform1i',None,I,I);u4=g('glUniform4f',None,I,F,F,F,F);u3=g('glUniform3f',None,I,F,F,F);u2=g('glUniform2f',None,I,F,F)
bindbuffer=g('glBindBuffer',None,U,U);enable=g('glEnableVertexAttribArray',None,U);disable=g('glDisableVertexAttribArray',None,U)
pointer=g('glVertexAttribPointer',None,U,I,U,C.c_ubyte,I,V);drawarrays=g('glDrawArrays',None,U,I,I)
def vbo(data):
 buf=U();g('glGenBuffers',None,I,C.POINTER(U))(1,C.byref(buf));bindbuffer(0x8892,buf)
 g('glBufferData',None,U,C.c_ssize_t,V,U)(0x8892,data.nbytes,data.ctypes.data,0x88E4);return buf.value
def texture(w,h,data=None,repeat=False):
 tex=U();g('glGenTextures',None,I,C.POINTER(U))(1,C.byref(tex))
 g('glBindTexture',None,U,U)(0x0de1,tex)
 g('glTexImage2D',None,U,I,I,I,I,I,U,U,V)(0x0de1,0,0x1908,w,h,0,0x1908,0x1401,data.ctypes.data if data is not None else None)
 for k,v in [(0x2801,0x2703 if repeat else 0x2601),(0x2800,0x2601),(0x2802,0x2901 if repeat else 0x812f),(0x2803,0x2901 if repeat else 0x812f)]:
  g('glTexParameteri',None,U,U,I)(0x0de1,k,v)
 if repeat:g('glGenerateMipmap',None,U)(0x0de1)
 return tex.value
mat=texture(128,128,np.fromfile(assets/'material.rgba',dtype=np.uint8),True)
def target(w,h,depth=False):
 tex=texture(w,h);fb=U();g('glGenFramebuffers',None,I,C.POINTER(U))(1,C.byref(fb))
 g('glBindFramebuffer',None,U,U)(0x8d40,fb)
 g('glFramebufferTexture2D',None,U,U,U,U,I)(0x8d40,0x8ce0,0x0de1,tex,0)
 if depth:
  db=U();g('glGenRenderbuffers',None,I,C.POINTER(U))(1,C.byref(db));g('glBindRenderbuffer',None,U,U)(0x8d41,db)
  g('glRenderbufferStorage',None,U,U,I,I)(0x8d41,0x81a5,w,h);g('glFramebufferRenderbuffer',None,U,U,U,U)(0x8d40,0x8d00,0x8d41,db)
 assert g('glCheckFramebufferStatus',U,U)(0x8d40)==0x8cd5
 return fb.value,tex,w,h
scene=target(W,H,True);bloomA=target(W//4,H//4);bloomB=target(W//4,H//4);reflectionTarget=target(W//3,H//3,True)
quadbuf=vbo(np.array([-1,-1,1,-1,-1,1,1,1],dtype=np.float32))
mesh={}
for file in assets.glob('*.bin'):
 data=np.fromfile(file,dtype=np.float32);mesh[file.stem]=(vbo(data),len(data)//9)
disk=[]
for k in range(24):
 for j in range(3):
  ang=2*math.pi*(k+j-1)/24
  disk.extend([0 if j==0 else math.cos(ang),0,0 if j==0 else math.sin(ang),0,1,0,0,0,0])
mesh['shadow']=(vbo(np.array(disk,dtype=np.float32)),len(disk)//9)
loc=[a(main,x) for x in ['aPosition','aNormal','aColor']]
def draw(name,x,z,y=0,angle=0,pitch=0,scale=(1,1,1),tint=(1,1,1,1)):
 buf,n=mesh[name];bindbuffer(0x8892,buf)
 u3(u(main,'uOffset'),x,y,z);u2(u(main,'uRotation'),math.cos(angle),math.sin(angle));u2(u(main,'uPitch'),math.cos(pitch),math.sin(pitch))
 u3(u(main,'uScale'),*scale);u4(u(main,'uTint'),*tint)
 for i,l in enumerate(loc):pointer(l,3,0x1406,0,36,i*12)
 drawarrays(4,0,n)
def bindtarget(t):
 g('glBindFramebuffer',None,U,U)(0x8d40,t[0]);g('glViewport',None,I,I,I,I)(0,0,t[2],t[3])
def bindtex(id,unit=0):
 g('glActiveTexture',None,U)(0x84c0+unit)
 g('glBindTexture',None,U,U)(0x0de1,id)
def post(p,src,second=0,tx=0,ty=0,motion=None):
 use(p);bindtex(src);ui(u(p,'uScene'),0)
 if second:bindtex(second,1);ui(u(p,'uBloom'),1)
 u2(u(p,'uTexel'),tx,ty)
 if motion is not None:
  g('glUniform4fv',None,I,I,C.POINTER(F))(u(p,'uMotion[0]'),4,(F*16)(*motion));u2(u(p,'uAspect'),W/H,1)
 bindbuffer(0x8892,quadbuf);q=a(p,'aQuad');enable(q);pointer(q,2,0x1406,0,8,0);drawarrays(5,0,4);disable(q);g('glActiveTexture',None,U)(0x84c0)
enablegl=g('glEnable',None,U);disablegl=g('glDisable',None,U)
g('glBlendFunc',None,U,U)(0x302,0x303);g('glDepthFunc',None,U)(0x0203)
scale=min(W/1600,H/1000)*.94;ox=(W-1600*scale)/2;oy=(H-1000*scale)/2
def frame(t,postfx=True,motionfx=True,reflectionfx=True):
 bots=[(435+60*math.sin(t),240),(1150,300),(450,760),(1140,750)]
 obs=[(740,280),(920,720),(550,510),(1150,520)]
 enablegl(0x0b71);g('glDepthMask',None,C.c_ubyte)(1)
 use(main);bindtex(mat);ui(u(main,'uSurface'),0)
 u4(u(main,'uCamera'),scale,ox,oy,0);u2(u(main,'uResolution'),W,H)
 for l in loc:enable(l)
 u1(u(main,'uReflectEnabled'),0)
 if postfx:
  bindtarget(reflectionTarget);g('glClearColor',None,F,F,F,F)(0,0,0,0);g('glClear',None,U)(0x4100)
  bindtex(0,1);ui(u(main,'uReflection'),1);g('glActiveTexture',None,U)(0x84c0)
  u1(u(main,'uEncoded'),1);u1(u(main,'uMode'),1);u1(u(main,'uMirror'),-1)
  for i,(x,z) in enumerate(obs):draw('obstacle'+str(i),x,z,angle=t if i==2 else 0)
  for i,(x,z) in enumerate(bots):
   draw('robot'+str(i)+'_'+str(i),x,z,angle=t+i*1.6)
   if i==1:draw('hammer1',x,z,48,t+i*1.6,1.43)
 bindtarget(scene if postfx else (0,0,W,H));g('glClearColor',None,F,F,F,F)(.0025,.004,.007,1);g('glClear',None,U)(0x4100)
 u1(u(main,'uEncoded'),1 if postfx else 0);u1(u(main,'uMirror'),1)
 if postfx:
  bindtex(reflectionTarget[1],1);ui(u(main,'uReflection'),1);u2(u(main,'uViewportInv'),1/W,1/H)
  u1(u(main,'uReflectEnabled'),1 if reflectionfx else 0);g('glActiveTexture',None,U)(0x84c0)
 u1(u(main,'uMode'),0);draw('arena',0,0)
 u1(u(main,'uReflectEnabled'),0);u1(u(main,'uMode'),2);enablegl(0x0be2);g('glDepthMask',None,C.c_ubyte)(0)
 for x,z in bots+obs:
  draw('shadow',x+38,z+26,1.05,.58,scale=(108,1,57),tint=(0,0,0,.58))
  draw('shadow',x,z,1.1,scale=(69,1,57),tint=(0,0,0,.78))
 g('glDepthMask',None,C.c_ubyte)(1);disablegl(0x0be2)
 u1(u(main,'uMode'),1)
 for i,(x,z) in enumerate(obs):draw('obstacle'+str(i),x,z,angle=t if i==2 else 0)
 for i,(x,z) in enumerate(bots):
  draw('robot'+str(i)+'_'+str(i),x,z,angle=t+i*1.6)
  if i==1:draw('hammer1',x,z,48,t+i*1.6,1.43)
 draw('mine2',820,515);draw('projectile',980,390,12,1)
 draw('pickup0',810,150);draw('pickup1',795,810)
 for l in loc:disable(l)
 if postfx:
  disablegl(0x0b71)
  bindtarget(bloomA);post(bright,scene[1],tx=1/W,ty=1/H)
  bindtarget(bloomB);post(blur,bloomA[1],tx=1/bloomA[2])
  bindtarget(bloomA);post(blur,bloomB[1],ty=1/bloomB[3])
  bindtarget((0,0,W,H))
  motions=[]
  for i,(x,z) in enumerate(bots):motions.extend([(x*scale+ox)/W,1-(z*scale+oy-18*scale)/H,.012 if i==0 and motionfx else 0,0])
  post(composite,scene[1],bloomA[1],motion=motions)
 assert g('glGetError',U)()==0
def capture(name):
 pixels=np.zeros((H,W,4),dtype=np.uint8)
 g('glReadPixels',None,I,I,I,I,U,U,V)(0,0,W,H,0x1908,0x1401,pixels.ctypes.data)
 Image.fromarray(pixels[::-1]).save(out/(name+'.png'))
 return pixels
frame(.5);pic=capture('arena-31')
assert np.std(pic[:,:,0:3])>15
frame(.5,motionfx=False);still=capture('sem-motion')
assert np.mean(np.abs(pic.astype(float)-still.astype(float)))>.02
frame(.5,reflectionfx=False);noref=capture('sem-reflexo')
assert np.mean(np.abs(pic.astype(float)-noref.astype(float)))>.003
frame(.5,False);direct=capture('sem-pos')
assert np.mean(np.abs(pic.astype(float)-direct.astype(float)))>.3
start=time.monotonic()
for i in range(25):frame(i*.05)
g('glFinish',None)()
print('OK - EGL Mesa: shader material, normal, roughness, luz, sombras, HDR, bloom e motion blur; %.1f FPS software (não é Android)'%(25/(time.monotonic()-start)))
# Offline selection portraits and a richer static arena for Canvas/desktop/iOS.
# Only writes assets if explicitly requested (normal test leaves resources intact).
if '--export-art' in sys.argv:
 art=Path('app/src/main/res/drawable-nodpi')
 use(main);bindtex(mat);ui(u(main,'uSurface'),0)
 u1(u(main,'uEncoded'),0);u1(u(main,'uMirror'),1);u1(u(main,'uReflectEnabled'),0)
 enablegl(0x0b71);g('glDepthMask',None,C.c_ubyte)(1)
 for l in loc:enable(l)
 for t in range(4):
  for cidx in range(4):
   g('glBindFramebuffer',None,U,U)(0x8d40,0);g('glViewport',None,I,I,I,I)(0,0,512,512)
   g('glClearColor',None,F,F,F,F)(0,0,0,0);g('glClear',None,U)(0x4100)
   u1(u(main,'uMode'),1);u4(u(main,'uCamera'),2.0,256,280,0);u2(u(main,'uResolution'),512,512)
   draw('robot'+str(t)+'_'+str(cidx),0,0,angle=-.48)
   if t==1:draw('hammer'+str(cidx),0,0,48,-.48,1.43)
   px=np.zeros((512,512,4),dtype=np.uint8)
   g('glReadPixels',None,I,I,I,I,U,U,V)(0,0,512,512,0x1908,0x1401,px.ctypes.data)
   im=Image.fromarray(px[::-1].copy());box=im.getbbox();assert box
   # fit consistently in the existing portrait card, with transparent padding.
   assert box[0]>2 and box[1]>2 and box[2]<510 and box[3]<510, (t,cidx,box)
   im=im.crop(box); k=258/max(im.size); im=im.resize((round(im.width*k),round(im.height*k)),Image.Resampling.LANCZOS)
   canvas=Image.new('RGBA',(300,300));canvas.alpha_composite(im,((300-im.width)//2,(300-im.height)//2))
   canvas.save(art/f'robot_preview_t{t}_c{cidx}.png',optimize=True)
 floor=target(1600,1000,True);bindtarget(floor);g('glClearColor',None,F,F,F,F)(.04,.06,.09,1);g('glClear',None,U)(0x4100)
 use(main);bindtex(mat);u1(u(main,'uMode'),0);u4(u(main,'uCamera'),1,0,0,0);u2(u(main,'uResolution'),1600,1000)
 draw('arena',0,0)
 px=np.zeros((1000,1600,4),dtype=np.uint8)
 g('glReadPixels',None,I,I,I,I,U,U,V)(0,0,1600,1000,0x1908,0x1401,px.ctypes.data)
 Image.fromarray(px[::-1].copy()).convert('RGB').quantize(colors=256).save(art/'arena_floor.png',optimize=True)
 print('OK - 16 portraits e arena estática exportados')
