"""Small pictures with a ball in the middle, or something else a pool game may show there."""
import numpy as np, colorsys, sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter
OUT=24; SS=3; N=OUT*SS; R0=N/3.2   # the picture is 3.2 radii wide
FONTS=None
def hsv(h,s,v): return np.array(colorsys.hsv_to_rgb(h%1,min(1,max(0,s)),min(1,max(0,v))))
yy,xx=np.mgrid[0:N,0:N].astype(np.float32); xx=xx+.5-N/2; yy=yy+.5-N/2
def smooth(a,b,x):
    t=np.clip((x-a)/(b-a),0,1); return t*t*(3-2*t)
def cloth(g):
    k=g.random()
    if k<.75: c=hsv(g.random(),g.uniform(.35,1),g.uniform(.15,.95))
    else: c=hsv(g.random(),g.uniform(0,.3),g.uniform(.05,.8))
    im=np.ones((N,N,3),np.float32)*c
    a=g.uniform(0,2*np.pi); im*=(1+g.uniform(0,.25)*(xx*np.cos(a)+yy*np.sin(a))/N)[...,None]
    k=g.random()
    if k<.2: # squares
        p=g.uniform(.8,4)*R0; q=(np.floor((xx+g.uniform(0,p))/p)+np.floor((yy+g.uniform(0,p))/p))%2; im*=(1-g.uniform(.05,.3)*q)[...,None]
    elif k<.3:
        p=g.uniform(.3,2)*R0; a=g.uniform(0,np.pi); im*=(1-g.uniform(.03,.2)*(np.sin((xx*np.cos(a)+yy*np.sin(a))*2*np.pi/p)>0))[...,None]
    if g.random()<.4: im+=g.normal(0,g.uniform(.005,.04),(N,N,1))
    return im,c
def over(im,a,c): return im*(1-a[...,None])+a[...,None]*c
def rot(g):
    q=g.normal(size=4); q/=np.linalg.norm(q); w,x,y,z=q
    return np.array([[1-2*(y*y+z*z),2*(x*y-z*w),2*(x*z+y*w)],[2*(x*y+z*w),1-2*(x*x+z*z),2*(y*z-x*w)],[2*(x*z-y*w),2*(y*z+x*w),1-2*(x*x+y*y)]])
def style(g):
    a=g.uniform(0,2*np.pi)
    return dict(light=(.6*np.cos(a),.6*np.sin(a)) if g.random()<.4 else (-.35,-.45),shade=g.uniform(0,.75),spot=g.uniform(.0,1) if g.random()<.85 else 0,tight=g.uniform(8,60),
      rim=g.uniform(0,.7) if g.random()<.5 else 0,out=g.uniform(.04,.14) if g.random()<.4 else 0,shadow=g.uniform(0,.6) if g.random()<.7 else 0,sh=(g.uniform(-.3,.35),g.uniform(0,.4)),soft=g.uniform(.05,.35),flat=g.random()<.25,band=g.uniform(.4,.65),num=g.uniform(.3,.55) if g.random()<.7 else 0)
def ball(g,im,cx,cy,r,st,like=None):
    x=(xx-cx)/r; y=(yy-cy)/r; d=np.hypot(x,y)
    if st['shadow']: 
        e=np.hypot(x-st['sh'][0],y-st['sh'][1]); im=im*(1-st['shadow']*(1-smooth(1-st['soft'],1+st['soft'],e)))[...,None]
    k=g.random()
    c=np.ones(3)*g.uniform(.85,1) if k<.14 else np.ones(3)*g.uniform(0,.12) if k<.24 else hsv(g.choice([0,.02,.07,.13,.16,.33,.4,.55,.62,.75,.8,.95])+g.normal(0,.03),g.uniform(.6,1),g.uniform(.25,1))
    plain=k<.24
    if like is not None and k>.24: h,s0,v0=colorsys.rgb_to_hsv(*np.clip(like,0,1)); c=hsv(h+g.normal(0,.05),s0+g.normal(0,.2),v0*g.uniform(.45,1.5) if g.random()<.7 else g.uniform(.3,1))
    z=np.sqrt(np.clip(1-d*d,0,1)); v=np.stack([x,y,z],-1)
    col=np.ones((N,N,3))*c
    white=np.ones(3)*g.uniform(.82,1)
    if st['flat'] and k>=.24 and g.random()<.5:
        q=g.uniform(.3,.7); col=over(col,1-smooth(q-.06,q+.06,np.hypot(x-g.uniform(-.35,.35),y-g.uniform(-.35,.35))),white)
    if not st['flat']:
        m=v@rot(g); aa=2.2/r; striped=k>=.24 and g.random()<.55
        if striped and g.random()<.4: # the band faces us, mostly with its number, between two white caps
            a=g.uniform(0,2*np.pi); t,u=g.normal(0,.3,2); z0=np.array([np.sin(t),np.sin(u),1.]); z0/=np.linalg.norm(z0); y0=np.array([np.cos(a),np.sin(a),0]); y0-=z0*(y0@z0); y0/=np.linalg.norm(y0)
            m=np.stack([v@np.cross(y0,z0),v@y0,v@z0],-1)
        if striped:
            a=smooth(st['band']-aa,st['band']+aa,np.abs(m[...,1])); col=over(col,a,white)
        if st['num'] and not(k<.14):
            for s in (1,-1):
                q=np.hypot(m[...,0],m[...,1]); a=(1-smooth(st['num']-aa,st['num']+aa,q))*(m[...,2]*s>0); col=over(col,a,white)
                if r>6:
                    w=g.uniform(.08,.14); u=m[...,0]; t=m[...,1]
                    gl=((np.abs(np.hypot(u,t-.1)-.13)<w/2)|((np.abs(u-.1)<w/2)&(np.abs(t)<.24)))&(m[...,2]*s>0); col=over(col,gl*.9*a,np.zeros(3))
        elif k<.14 and g.random()<.35:
            a=(1-smooth(.12,.2,np.hypot(m[...,0],m[...,1]))); col=over(col,a,hsv(g.choice([0,.6]),.9,.8))
        lx,ly=st['light']; l=np.clip(x*lx+y*ly+z*np.sqrt(max(0,1-lx*lx-ly*ly)),0,1)
        col=col*(1-st['shade']+st['shade']*l)[...,None]; col=col*(1-st['rim']*np.clip(d,0,1)**5)[...,None]
        h=st['spot']*np.exp(-st['tight']*((x-lx*.75)**2+(y-ly*.75)**2)); col=col+h[...,None]*(1-col)
    if st['out']: col=over(col,smooth(1-st['out']-.04,1-st['out']+.02,d),np.ones(3)*g.uniform(0,.15))
    return over(im,1-smooth(1-1.6/r,1+.6/r,d),col)
def line(im,x0,y0,x1,y1,w,c,a=1.):
    dx,dy=x1-x0,y1-y0; L=max(1e-3,np.hypot(dx,dy)); t=np.clip(((xx-x0)*dx+(yy-y0)*dy)/L/L,0,1)
    d=np.hypot(xx-x0-t*dx,yy-y0-t*dy); return over(im,a*(1-smooth(w/2-1,w/2+1,d)),c)
def stick(g,im,px,py,a,w=None):
    w=w or g.uniform(.25,.95)*R0; c=hsv(g.uniform(0,.15) if g.random()<.7 else g.random(),g.uniform(.2,.9),g.uniform(.4,1)); L=6*R0; ux,uy=np.cos(a),np.sin(a)
    if g.random()<.5: im=line(im,px+.3*R0,py+.35*R0,px+.3*R0+L*ux,py+.35*R0+L*uy,w*1.2,np.zeros(3),g.uniform(.1,.5))
    im=line(im,px,py,px+L*ux,py+L*uy,w,c); im=line(im,px-uy*w*.2,py+ux*w*.2,px-uy*w*.2+L*ux,py+ux*w*.2+L*uy,w*.3,np.clip(c*1.3,0,1),.6)
    if g.random()<.6: im=line(im,px,py,px+.25*R0*ux,py+.25*R0*uy,w,np.ones(3)*g.uniform(.7,1) if g.random()<.6 else np.array([.1,.2,.4]))
    return im
def ring(im,cx,cy,r,w,c,a): return over(im,a*(1-smooth(w/2-.8,w/2+.8,np.abs(np.hypot(xx-cx,yy-cy)-r))),c)
def guides(g,im,cx=0,cy=0):
    c=np.ones(3)*g.uniform(.7,1) if g.random()<.8 else hsv(g.random(),.8,.9)
    for _ in range(g.integers(1,3)):
        a=g.uniform(0,2*np.pi); im=line(im,cx,cy,cx+5*R0*np.cos(a),cy+5*R0*np.sin(a),g.uniform(.06,.25)*R0,c,g.uniform(.4,1))
    return im
def text(g,im):
    p=Image.new('L',(N,N),0); d=ImageDraw.Draw(p); s=int(g.uniform(.6,3.2)*R0)
    ch=''.join(chr(g.choice(list(range(48,58))+list(range(65,91))+list(range(97,123)))) for _ in range(g.integers(1,5)))
    d.text((N/2+g.uniform(-.3,.3)*R0,N/2+g.uniform(-.3,.3)*R0),ch,255,ImageFont.load_default(s),anchor='mm')
    c=np.ones(3)*g.uniform(.8,1) if g.random()<.6 else hsv(g.random(),g.random(),g.random())
    return over(im,np.asarray(p,np.float32)/255*g.uniform(.3,1),c)
def far(g,lo=2.0,hi=2.5):
    a=g.uniform(0,2*np.pi); d=g.uniform(lo,hi)*R0; return d*np.cos(a),d*np.sin(a)
def finish(g,im):
    im=np.clip(im,0,1); p=Image.fromarray((255*im).astype(np.uint8))
    if g.random()<.15: k=int(g.integers(14,24)); p=p.resize((k,k),Image.BOX).resize((N,N),Image.NEAREST)
    if g.random()<.4: p=p.filter(ImageFilter.GaussianBlur(g.uniform(.3,2.2)))
    q=np.asarray(p.resize((OUT,OUT),Image.BOX),np.float32)/255
    if g.random()<.4: q=q*g.uniform(.6,1.15)+g.uniform(-.05,.05)
    if g.random()<.3: q=q+g.normal(0,.02,q.shape)
    return np.clip(q*255,0,255).astype(np.uint8)
def sample(g,pos):
    im,c=cloth(g); st=style(g); r=R0*g.uniform(.9,1.1)
    if g.random()<.15: # a cushion beside it
        a=g.uniform(0,2*np.pi); e=xx*np.cos(a)+yy*np.sin(a); im=over(im,smooth(1.02*R0,1.08*R0,e+0),np.clip(c*g.uniform(.5,1.5),0,1) if g.random()<.6 else hsv(g.random(),.6,.5))
    if pos:
        if g.random()<.2: im=guides(g,im)
        for _ in range(g.choice([0,0,0,1,2,3])):
            x,y=far(g); im=ball(g,im,x,y,r,st)
        x,y=g.normal(0,.07,2)*R0; im=ball(g,im,x,y,r,st,c if g.random()<.15 else None)
        if g.random()<.12: a=g.uniform(0,2*np.pi); im=stick(g,im,1.15*R0*np.cos(a),1.15*R0*np.sin(a),a)
        elif g.random()<.06: a=g.uniform(0,2*np.pi); o=g.uniform(.3,1)*R0; im=stick(g,im,-4*R0*np.cos(a)-o*np.sin(a),-4*R0*np.sin(a)+o*np.cos(a),a,g.uniform(.25,.6)*R0)
        if g.random()<.12: im=ring(im,x,y,R0*g.uniform(1.12,1.4),g.uniform(.05,.14)*R0,np.ones(3)*g.uniform(.7,1),g.uniform(.4,1))
        if g.random()<.06: im=guides(g,im)
        return finish(g,im)
    k=g.choice(['none','off','between','ring','text','stick','pocket','disc','size','shadow','logo','lines','edge','box','veil','blob','ghost','poly','mark'],p=[.04,.14,.07,.09,.05,.09,.05,.06,.07,.03,.03,.04,.03,.02,.02,.02,.09,.04,.02])
    n=lambda: g.choice([0,0,0,1,2])
    if k=='off':
        x,y=far(g,.38,1.9); im=ball(g,im,x,y,r,st)
        if g.random()<.3: a=np.arctan2(y,x)+g.uniform(2,4.3); im=ball(g,im,x+2.05*r*np.cos(a),y+2.05*r*np.sin(a),r,st)
    elif k=='between':
        a=g.uniform(0,2*np.pi); d=g.uniform(1,1.3)*R0
        for i in range(g.choice([2,2,3])): im=ball(g,im,d*np.cos(a+i*2.1*(1 if g.random()<.5 else 1.5)),d*np.sin(a+i*2.1),r,st)
    elif k=='ring':
        if g.random()<.5: im=guides(g,im)
        if g.random()<.35: im=over(im,g.uniform(.1,.5)*(1-smooth(r-1,r+1,np.hypot(xx,yy))),np.ones(3)*g.choice([0,1]))
        im=ring(im,g.normal(0,.05)*R0,g.normal(0,.05)*R0,R0*g.uniform(.7,1.3),g.uniform(.05,.3)*R0,np.ones(3)*g.uniform(.6,1) if g.random()<.7 else hsv(g.random(),.9,.9),g.uniform(.4,1))
        if g.random()<.3: a=np.pi/4; im=line(im,-.7*R0,-.7*R0,.7*R0,.7*R0,.12*R0,np.ones(3))
    elif k=='text': im=text(g,im)
    elif k=='stick': a=g.uniform(0,2*np.pi); o=g.uniform(-.4,.4)*R0; s=g.uniform(-4,.6)*R0; im=stick(g,im,s*np.cos(a)-o*np.sin(a),s*np.sin(a)+o*np.cos(a),a,g.uniform(.3,1.8)*R0)
    elif k=='pocket':
        x,y=far(g,0,1.2); q=g.uniform(1.35,2.4)*R0; d=np.hypot(xx-x,yy-y); im=over(im,1-smooth(q-1,q+1,d),np.ones(3)*g.uniform(0,.1))
        if g.random()<.5: im=ring(im,x,y,q*1.05,g.uniform(.1,.4)*R0,hsv(g.random(),g.uniform(0,.7),g.uniform(.2,.9)),1)
    elif k=='disc': # marks on the cloth and see-through discs
        d=np.hypot(xx,yy); q=R0*g.uniform(.25,1.2); cc=np.clip(c*g.uniform(.4,1.6),0,1) if g.random()<.7 else np.ones(3)*g.choice([0,1]); im=over(im,g.uniform(.12,.45)*(1-smooth(q-g.uniform(1,5),q+1,d)),cc)
    elif k=='size': im=ball(g,im,*(g.normal(0,.1,2)*R0),R0*(g.uniform(.3,.62) if g.random()<.5 else g.uniform(1.5,2.3)),st)
    elif k=='shadow': d=np.hypot(xx,yy); im=im*(1-g.uniform(.1,.6)*(1-smooth(.5*R0,g.uniform(.9,1.6)*R0,d)))[...,None]
    elif k=='logo':
        for _ in range(g.integers(2,6)): im=ring(im,g.uniform(-1.5,1.5)*R0,g.uniform(-1.5,1.5)*R0,g.uniform(.4,3)*R0,g.uniform(.1,.6)*R0,np.clip(c*g.uniform(.5,1.6),0,1),g.uniform(.3,1))
    elif k=='lines': im=guides(g,im,*far(g,0,1.5)); im=guides(g,im,*far(g,0,1.5))
    elif k=='edge': a=g.uniform(0,2*np.pi); im=over(im,smooth(-1,1,xx*np.cos(a)+yy*np.sin(a)-g.uniform(-.8,.8)*R0),hsv(g.random(),g.random(),g.random()))
    elif k=='box':
        w,h=g.uniform(.5,1.4,2)*R0; im=over(im,((np.abs(xx)<w)&(np.abs(yy)<h))*1.,hsv(g.random(),g.random(),g.random()))
    elif k=='ghost': # the circle games draw where the balls will meet, filled or not, with what leads away from it
        q=R0*g.uniform(.85,1.25); w=g.uniform(.12,.4)*R0; x,y=g.normal(0,.06,2)*R0; e=np.hypot(xx-x,yy-y)
        if g.random()<.75: im=over(im,(g.uniform(.3,1) if g.random()<.6 else 1)*(1-smooth(q-1,q+1,e)),np.ones(3)*g.uniform(0,.35) if g.random()<.4 else hsv(g.random(),g.random(),g.uniform(.05,.6)))
        c2=np.ones(3)*g.uniform(.75,1) if g.random()<.75 else hsv(g.random(),.8,.9); im=ring(im,x,y,q,w,c2,1)
        for _ in range(g.integers(1,4)):
            a=g.uniform(0,2*np.pi); o=g.choice([0,0,1])*q; im=line(im,x+o*np.cos(a),y+o*np.sin(a),x+5*R0*np.cos(a),y+5*R0*np.sin(a),g.uniform(.5,1)*w,c2)
        if g.random()<.3: a=g.uniform(0,2*np.pi); im=stick(g,im,g.uniform(1,2)*R0*np.cos(a),g.uniform(1,2)*R0*np.sin(a),a)
    elif k=='poly':
        for _ in range(g.integers(1,4)):
            x,y=g.normal(0,.5,2)*R0; c2=hsv(g.random(),g.uniform(.4,1),g.uniform(.6,1)); w=g.uniform(.08,.35)*R0
            for _ in range(g.integers(1,4)): a=g.uniform(0,2*np.pi); im=line(im,x,y,x+5*R0*np.cos(a),y+5*R0*np.sin(a),w,c2)
            if g.random()<.5: im=ring(im,x,y,g.uniform(.6,1.1)*R0,w,c2,1)
    elif k=='mark':
        q=g.uniform(.15,.5)*R0; x,y=g.normal(0,.3,2)*R0; d=np.abs(xx-x)+np.abs(yy-y) if g.random()<.5 else np.maximum(np.abs(xx-x),np.abs(yy-y)); im=over(im,1-smooth(q-1,q+1,d),np.ones(3)*g.uniform(.6,1))
    elif k=='veil': im=im*.3+.7*hsv(g.random(),g.random(),g.random()*.5); im=text(g,im)
    elif k=='blob':
        for _ in range(g.integers(2,7)): x,y=g.uniform(-1,1,2)*R0; im=over(im,1-smooth(0,1,(np.hypot(xx-x,yy-y)/R0-g.uniform(.1,.6))*8),hsv(g.random(),g.random(),g.random()))
    for _ in range(n()) if k not in('off','between','pocket') else []:
        x,y=far(g,2.0,2.6); im=ball(g,im,x,y,r,st)
    if k in('none',) and g.random()<.5: im=guides(g,im,*far(g,1.2,2.5))
    return finish(g,im)
def part(seed,n):
    g=np.random.default_rng(seed); y=(np.arange(n)%2).astype(np.uint8); return np.stack([sample(g,bool(b)) for b in y]),y
if __name__=='__main__':
    from multiprocessing import Pool; import time
    n,first,name=int(sys.argv[1]),int(sys.argv[2]),sys.argv[3]; t=time.time()
    with Pool(4) as p: z=p.starmap(part,[(first+i,500) for i in range(n//500)])
    np.savez(name,x=np.concatenate([a for a,_ in z]),y=np.concatenate([b for _,b in z])); print(name,n,'%.0fs'%(time.time()-t))
