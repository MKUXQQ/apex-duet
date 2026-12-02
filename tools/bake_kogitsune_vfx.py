"""Ramps painted in blade space. u is measured trail age, v runs from the tip inward."""
import math
import subprocess
import sys
from pathlib import Path
from PIL import Image

def ramp(a,b,x):
    x=max(0,min(1,(x-a)/(b-a)))
    return x*x*(3-2*x)

def mix(a,b,f):
    return [x+(y-x)*f for x,y in zip(a,b)]

def bell(x,w):
    return math.exp(-(x/w)**2)

def edge(u,v):
    d=v-.47
    core=bell(d,.081)
    return (*mix(mix((255,13,42),(255,70,61),bell(d,.19)),(255,244,217),core),255*(.49*bell(d,.25)+.51*bell(d,.11)))

def wake(u,v):
    # In the film the newest arc is ivory at the rim. It bleeds into a saturated
    # carmine body with forked brush cuts; only a thin red thread survives at its far end.
    rim=.115
    white=bell(v-rim,.050)*(1-ramp(.25,.83,u))
    heat=bell(v-rim,.16)
    body=(1-ramp(.28,.94,v))*(1-.42*u)
    mottled=0
    for i,(start,stop,base,lean) in enumerate(((.01,.66,.31,.25),(.13,.83,.69,-.14),(.33,.98,.55,-.20))):
        age=(u-start)/(stop-start)
        if not 0<age<1:continue
        env=math.sin(math.pi*age)
        axis=base+lean*age+.12*math.sin(4*age+i+2*v)*env
        mottled=max(mottled,env*bell(v-axis,.10*env+.008))
    tone=mix((95,2,22),(252,5,31),min(1,body*1.08))
    tone=mix(tone,(33,4,20),mottled*.86)
    tone=mix(tone,(255,67,57),heat)
    tone=mix(tone,(255,248,221),white)
    alpha=ramp(0,.060,v)*(1-ramp(.57,.99,v))*min(1,1.13*body+.55*heat)
    return (*tone,255*alpha)

def cloud(u,v):
    # The 45.97s frame shows pointed, sooty tongues shearing away from the blade.
    if u<.0001 or u>.9999:return 28,21,28,0
    lift=1-v
    curl=.23+.43*lift+.082*math.sin(5.8*lift+.65)
    density=0
    for j,(offset,extent,width) in enumerate(((0,1,.19),(.19,.78,.13),(-.22,.64,.16))):
        branch=curl+offset*lift+.038*math.sin(8*lift+j)
        w=width*(1-.77*lift)
        density+=bell(u-branch,w)*(1-ramp(.16,extent,lift))
    breakup=.23+.77*(.5+.5*math.sin(28*u-12*lift+2.8*math.sin(lift*9+u*8)))
    density=min(1,density*(.66+.34*breakup))*ramp(0,.09,lift)*ramp(0,.14,u)*(1-ramp(.87,1,u))
    return (13+21*breakup,10+13*breakup,12+13*breakup,255*density)

def steel(u,v):
    h=.5+.5*math.sin(13*u+.7+v*2.9)
    color=mix((15,14,20),(44,28,35),h)
    color=mix(color,(128,118,117),bell(v-.08,.095)*(.67+u*.24))
    return (*color,255)

def coil(u,v):
    # Black lacquer with a thin glowing rim on the advancing side of the helix.
    s=math.sin(math.pi*u)**.37
    axis=.31+.055*math.sin(9*u)
    a=ramp(.02,.25,v)*(1-ramp(.62,.98,v))*s
    a*=.60+.40*(1-ramp(.64,1,u))
    hot=bell(v-axis,.115)*(.30+.70*abs(math.sin(u*8+.8))**5)
    return (*mix((21,1,11),(255,37,31),hot),255*a)

def finish(hit,u,v):
    if hit==2:
        # The point is a single wedge: ivory facets converge at the tip; the two
        # curved dark tails split off only toward the wrist.
        rim=.175
        thick=.86-.45*u
        end=1-ramp(.68,1,u)
        d=(v-rim)/thick
        crown=bell(v-rim,.056+.025*(1-u))
        lower=bell(d-(.73-.25*u),.105)*(1-ramp(.08,.35,u))
        veins=.5+.5*math.sin(21*v-4*u+2.9*math.sin(9*u+3*v))
        b=ramp(-.06,.08,d)*(1-ramp(.72+.17*veins,1+.12*veins,d))
        color=mix((104,0,14),(235,13,28),(.42+.58*veins)*(1-.32*u))
        color=mix(color,(36,1,9),ramp(.30,.85,d)*(.38+.62*veins))
        glow=max(crown,lower)
        color=mix(color,(255,241,206),min(1,glow*(.17+1.35*(1-ramp(.10,.81,u)))))
        alpha=max(b*.97,glow*.96, .16*bell(v-rim,.18))*(1-ramp(.69+.18*veins,1,u))
        return (*color,255*alpha*end)
    rim=.18+.010*math.sin(5*u+.7*hit)
    # Separate tongues have pointed ends and cut through one another.
    base=mix((246,1,26),(67,1,19),ramp(.25,.77,v))
    alpha=0
    for j,(level,stop,half,col) in enumerate((
        (.00,1,.10,(245,10,32)),(.17,.93,.26,(246,3,34)),
        (.31,.79,.22,(151,1,22)),(.51,.86 if hit==2 else .71,.21,(66,1,22)),(.68,.71 if hit==2 else .55,.15,(35,3,16)))):
        tip=(1-ramp(.22,stop,u))**.72
        axis=rim+level*(.74+.37*math.sin(2.2*u+.32*hit))+.115*math.sin((5.2+j)*u+.91*j)*math.sin(math.pi*u)
        w=half*(.13+.87*tip)
        strength=(1-ramp(.65*w,1.23*w,abs(v-axis)))*(1-ramp(stop-.08,stop,u))
        base=mix(base,col,.86*strength)
        alpha=max(alpha,strength*(.99-.038*j))
    # Hot rim and one secondary taper united at the cutting point.
    # Two pointed negative cuts open inside the body; leave a connected red edge.
    for initial,slope,phase,length in ((.46,.39,.4,.55),(.61,-.47,1.8,.72)):
        a=(u-.19)/length
        if not 0<a<1:continue
        envelope=math.sin(math.pi*a)
        center=initial+slope*a+.08*math.sin(5*a+phase)*envelope
        cut=envelope*(1-ramp(.015*envelope,.056*envelope,abs(v-center)))
        base=mix(base,(27,2,15),cut*.94)
        alpha*=1-.30*cut
    glow=bell(v-rim,.135)
    core=bell(v-rim,.049 if hit<2 else .067)
    hot=1-ramp(.11 if hit==2 else .32, .63 if hit==2 else .82,u)
    base=mix(base,(255,44,54),glow*.79)
    base=mix(base,(255,249,232),min(1,core*hot*1.58))
    slash=rim+.19+.08*math.sin(u*7)*math.sin(math.pi*u)
    base=mix(base,(254,14,39),bell(v-slash,.034)*math.sin(math.pi*u)**.8*.86)
    alpha=max(alpha,glow*.53*hot)
    endfade=1-ramp(.89,1,u)
    return (*base,255*alpha*endfade)

def tip_flash(u,v):
    x,y=(u-.5)*2,(v-.5)*2
    n=math.sqrt(x*x+y*y)
    hot=math.exp(-n*n*34)
    glow=math.exp(-n*n*5)*(1-ramp(.77,1,n))
    return (*mix((255,36,15),(255,242,195),hot),255*(.54*glow+.46*hot))

def reference_brush(tex, source, ffmpeg):
    # An empty frame from the same stationary camera allows recovery of the detached
    # ink/white stroke without retaining the room, watermark, arms or the actual blade.
    def frame(t):
        cmd=[str(ffmpeg),'-v','error','-ss',str(t),'-i',str(source),'-frames:v','1',
             '-vf','scale=640:360','-f','rawvideo','-pix_fmt','rgb24','pipe:1']
        return Image.frombytes('RGB',(640,360),subprocess.check_output(cmd))
    empty=frame(63.90)
    for kind,time in enumerate((59.267,61.333)):
        captured=frame(time)
        for j in range(80):
            v=j/79
            for i in range(256):
                u=i/255
                # Map this unwrapped strip to a location inside the fully on-screen portion.
                # Out-of-frame ends extend only the optical profile of the nearest visible column.
                x=max(2,min(317,(-31+447*u if kind==0 else 353-417*u)))
                ur=(x+31)/447 if kind==0 else (353-x)/417
                width=(61 if kind==0 else 52)*(.03+.97*(1-ur)**.8)
                spine=173-.496*x if kind==0 else 89+12*(x-155)**2/165**2
                y=spine+(v-.18)*width
                if not 1<=2*y<=358:
                    # Saturated red bleeds out at the near, cropped end of the diagonal.
                    y=min(178.5,max(1,y))
                    border=1-ramp(.52,1,v)
                else:border=1
                ix,iy=round(x*2),round(y*2)
                c=captured.getpixel((ix,iy));b=empty.getpixel((ix,iy))
                d=[k-l for k,l in zip(c,b)]
                # Minimum opacity satisfying all three channels of a normal alpha blend.
                low=max(max(0,z)/(255.01-k) if z>0 else -z/(k+.01) for z,k in zip(d,b))
                delta=max(map(abs,d))
                a=min(1,low*1.14)*ramp(4,15,delta)
                clean=ramp(1,16,(c[0]-c[2])-(b[0]-b[2]))
                # Neutral occlusion is the black ink; blue/grey video compression edges drop out.
                clean=max(clean,.91*ramp(9,51,-sum(d)/3))
                clean=max(clean,ramp(21,72,min(d)))
                if a<.01 or clean<.04:
                    tex.putpixel((i,256+80*kind+j),(0,0,0,0));continue
                ink=[min(255,max(0,round((k-(1-a)*l)/a))) for k,l in zip(c,b)]
                a*=clean*border*(1-ramp(.84,1,u))*ramp(0,.085,v)*(1-ramp(.88,1,v))
                tex.putpixel((i,256+80*kind+j),tuple(ink+[round(255*a)]))

regions=((0,48,edge),(48,128,wake),(128,208,cloud),(208,232,steel),(232,256,coil),
         (256,336,lambda u,v:finish(0,u,v)),(336,416,lambda u,v:finish(1,u,v)),(416,496,lambda u,v:finish(2,u,v)),(496,512,tip_flash))
tex=Image.new("RGBA",(256,512))
for start,end,fn in regions:
    for y in range(start,end):
        for x in range(256):
            vals=fn(x/255,(y-start)/(end-start-1))
            tex.putpixel((x,y),tuple(round(min(255,max(0,k))) for k in vals))
out=Path(__file__).resolve().parents[1]/'src/main/resources/assets/apexduet/textures/item/fox_blades_fx.png'
if len(sys.argv)==3:
    reference_brush(tex,Path(sys.argv[1]),Path(sys.argv[2]))
elif out.is_file():
    with Image.open(out) as actual:
        tex.paste(actual.crop((0,256,256,416)),(0,256))
tex.save(out)
