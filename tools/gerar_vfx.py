"""Original compact translucent sprites for the real-time arena overlay."""
from pathlib import Path
import numpy as np
from PIL import Image,ImageFilter

out=Path(__file__).resolve().parent.parent/'app/src/main/res/drawable-nodpi'
out.mkdir(parents=True,exist_ok=True)
N=112
rng=np.random.default_rng(4123)
y,x=np.mgrid[0:N,0:N].astype(float);x=(x+.5-N/2)/(N/2);y=(y+.5-N/2)/(N/2)
r=np.sqrt(x*x+y*y);a=np.arctan2(y,x)
def noise_grid(size,seed):
    gen=np.random.default_rng(seed)
    im=Image.fromarray(np.uint8(gen.random((size,size))*255)).resize((N,N),Image.Resampling.BICUBIC)
    return np.asarray(im).astype(float)/255
n=.5*noise_grid(7,1)+.32*noise_grid(17,2)+.18*noise_grid(35,3)
def rgba(name,col,alpha):
    arr=np.zeros((N,N,4),dtype=np.uint8)
    arr[:,:,:3]=np.uint8(np.clip(col,0,255));arr[:,:,3]=np.uint8(np.clip(alpha*255,0,255))
    Image.fromarray(arr).save(out/(name+'.png'),optimize=True)
# broad billows, soft absorptive border and bright smoke rim
cloud=np.clip(1-(r+.32*(n-.5))**1.75,0,1)
cloud=cloud**1.7*(.47+.53*n)
gray=55+75*n+20*(-y)
rgba('fx_smoke',np.stack([gray*.95,gray,gray*1.06],axis=-1),cloud*.82)
# combustible vapor: white center, heated orange core and fragmented red outer fringe
jag=.07*np.sin(a*11)+.045*np.sin(a*17+1.3)+.2*(n-.55)
d=np.clip(r+jag,0,1.5)
heat=np.clip(1-d*1.3,0,1)
col=np.stack([np.full_like(r,255),50+205*np.clip(heat*1.3,0,1),12+230*heat**2.1],axis=-1)
alpha=np.clip(1-d,0,1)**1.65*(.55+.45*n)
rgba('fx_fire',col,alpha)
# Color-specific glow stamps; inner white-hot highlight, diffuse circular falloff.
for name,base in [('amber',(255,148,48)),('cyan',(32,197,255)),('violet',(161,82,255)),('green',(54,255,153)),('pink',(255,80,183))]:
    f=np.exp(-r*r*10)
    col=np.array(base)[None,None,:]+(255-np.array(base))[None,None,:]*f[:,:,None]
    alpha=(.60*np.exp(-r*r*11)+.40*np.exp(-r*r*3.2))*np.clip((1-r)*4,0,1)
    rgba('fx_glow_'+name,col,alpha)
print('Generated',len(list(out.glob('fx_*.png'))),'sprites')
