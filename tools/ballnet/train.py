import jax, jax.numpy as jnp, numpy as np, time, sys
Z=[np.load(n) for n in('train2.npz','train3.npz')]; X=np.concatenate([z['x'] for z in Z]); Y=np.concatenate([z['y'] for z in Z]).astype(np.float32); z=np.load('val.npz'); VX,VY=z['x'],z['y']
g=np.random.default_rng(0)
def init(*s): return (g.normal(size=s)*np.sqrt(2/np.prod(s[:-1]))).astype(np.float32)
C=[16,32,40]; H=32
P=dict(a=init(5,5,3,C[0]),ab=np.zeros(C[0],np.float32),b=init(3,3,C[0],C[1]),bb=np.zeros(C[1],np.float32),c=init(3,3,C[1],C[2]),cb=np.zeros(C[2],np.float32),d=init(6*6*C[2],H),db=np.zeros(H,np.float32),e=init(H,1),eb=np.zeros(1,np.float32))
cv=lambda x,w,s,p:jax.lax.conv_general_dilated(x,w,(s,s),[(p,p)]*2,dimension_numbers=('NHWC','HWIO','NHWC'))
def net(P,x):
    x=x/255.-.5; r=jax.nn.relu
    x=r(cv(x,P['a'],2,2)[:, :12,:12]+P['ab']); x=r(cv(x,P['b'],2,1)[:, :6,:6]+P['bb']); x=r(cv(x,P['c'],1,1)+P['cb'])
    return (r(x.reshape(x.shape[0],-1)@P['d']+P['db'])@P['e']+P['eb'])[:,0]
def loss(P,x,y): l=net(P,x); return jnp.mean(jnp.maximum(l,0)-l*y+jnp.log1p(jnp.exp(-jnp.abs(l))))+1e-5*sum(jnp.sum(v*v) for v in jax.tree.leaves(P))
@jax.jit
def step(P,M,V,t,lr,x,y):
    G=jax.grad(loss)(P,x,y); M=jax.tree.map(lambda m,a:.9*m+.1*a,M,G); V=jax.tree.map(lambda v,a:.999*v+.001*a*a,V,G)
    return jax.tree.map(lambda p,m,v:p-lr*(m/(1-.9**t))/(jnp.sqrt(v/(1-.999**t))+1e-8),P,M,V),M,V
ev=jax.jit(net); M=jax.tree.map(np.zeros_like,P); V=M; t=0; T=time.time(); E=int(sys.argv[1]); B=128; total=E*(len(X)//B)
for e in range(E):
    o=g.permutation(len(X))
    for i in range(len(X)//B):
        t+=1; j=np.sort(o[i*B:i*B+B]); x=X[j].astype(np.float32); k=g.integers(8)
        if k&1: x=x[:,::-1]
        if k&2: x=x[:,:,::-1]
        if k&4: x=x.transpose(0,2,1,3)
        P,M,V=step(P,M,V,t,2e-3*.5*(1+np.cos(np.pi*t/total)),x,Y[j])
    l=np.concatenate([ev(P,VX[i:i+1000].astype(np.float32)) for i in range(0,len(VX),1000)])
    print(e,'%.0fs'%(time.time()-T),'ball missed %.2f%% false ball %.2f%%'%(100*np.mean(l[VY==1]<0),100*np.mean(l[VY==0]>0)),flush=True)
np.savez('net.npz',**{k:np.asarray(v) for k,v in P.items()})
