/* Minimal EWMH peer for deterministic fullscreen protocol tests, not a desktop WM. */
#include <X11/Xlib.h>
#include <X11/Xatom.h>
#include <stdio.h>
int main(void) {
    Display *d = XOpenDisplay(NULL); if (!d) return 1;
    Window root = DefaultRootWindow(d), owner = None;
    Atom state = XInternAtom(d, "_NET_WM_STATE", False);
    Atom fullscreen = XInternAtom(d, "_NET_WM_STATE_FULLSCREEN", False);
    int oldx = 0, oldy = 0; unsigned oldw = 900, oldh = 650, border, depth;
    XSelectInput(d, root, SubstructureNotifyMask); XSync(d, False);
    puts("ready"); fflush(stdout);
    for (;;) {
        XEvent e; XNextEvent(d, &e);
        if (e.type != ClientMessage || e.xclient.message_type != state || (Atom)e.xclient.data.l[1] != fullscreen) continue;
        Window w = e.xclient.window, unused;
        if (e.xclient.data.l[0] == 1) {
            if (owner != w) { XGetGeometry(d, w, &unused, &oldx, &oldy, &oldw, &oldh, &border, &depth); owner = w; }
            XChangeProperty(d, w, state, XA_ATOM, 32, PropModeReplace, (unsigned char *)&fullscreen, 1);
            XMoveResizeWindow(d, w, 0, 0, DisplayWidth(d, DefaultScreen(d)), DisplayHeight(d, DefaultScreen(d)));
        } else if (owner == w) {
            XDeleteProperty(d, w, state); XMoveResizeWindow(d, w, oldx, oldy, oldw, oldh); owner = None;
        }
        XFlush(d);
    }
}
