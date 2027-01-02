Trains the small net in `BallNet.java` that tells balls from everything else. Needs Python with numpy, jax and Pillow.

    python gen.py 110000 5000 train2.npz
    python gen.py 130000 9000 train3.npz
    python gen.py 10000 800000 val.npz
    python train.py 10
    python export.py ../../app/src/main/resources/com/qaseda/aimline/balls.net

All pictures are drawn by `gen.py`. Widths of the layers in `train.py` and `BallNet.java` have to match.
