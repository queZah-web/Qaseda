package com.qaseda.padview;

interface IScreen {
    void destroy() = 16777114; // reserved by Shizuku
    /** Switches to 4:3 and restores once pkg leaves the foreground. Returns null, or an error. */
    String start(String pkg) = 1;
    /** Returns null, or an error. */
    String restore() = 2;
}
