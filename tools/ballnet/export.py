"""Writes the trained net for BallNet.java: each array as its largest value and 16 bit numbers."""
import numpy as np, struct, sys
P=np.load('net.npz')
with open(sys.argv[1],'wb') as f:
    for k in ('a','ab','b','bb','c','cb','d','db','e','eb'):
        v=P[k].astype(np.float32).ravel(); m=float(np.abs(v).max())
        f.write(struct.pack('>if',v.size,m)); f.write(np.rint(v/m*32767).astype('>i2').tobytes())
