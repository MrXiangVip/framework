#include <X11/Xlib.h>
#include <X11/Xatom.h>
#include <X11/keysym.h>
#include <stdlib.h>
#include <string.h>

static Window find(Display *d, Window window, unsigned long pid, int depth) {
    Atom type; int format; unsigned long count, after; unsigned char *data = NULL;
    XGetWindowProperty(d, window, XInternAtom(d, "_NET_WM_PID", False), 0, 1, False,
        XA_CARDINAL, &type, &format, &count, &after, &data);
    if (data) {
        int match = format == 32 && count == 1 && *(unsigned long *)data == pid;
        XFree(data); if (match) return window;
    }
    Window root, parent, *children = NULL, result = None; unsigned int size;
    if (depth > 0 && XQueryTree(d, window, &root, &parent, &children, &size)) {
        for (unsigned int i = 0; i < size && !result; i++) result = find(d, children[i], pid, depth - 1);
        XFree(children);
    }
    return result;
}
int main(int argc, char **argv) {
    if (argc != 5) return 2;
    Display *d = XOpenDisplay(NULL); if (!d) return 3;
    Window window = find(d, DefaultRootWindow(d), strtoul(argv[1], NULL, 10), 8);
    if (!window) { XCloseDisplay(d); return 4; }
    XEvent event; memset(&event, 0, sizeof(event));
    int x = atoi(argv[3]), y = atoi(argv[4]); long mask;
    if (!strcmp(argv[2], "move")) {
        event.xmotion.type = MotionNotify; event.xmotion.display = d; event.xmotion.window = window;
        event.xmotion.root = DefaultRootWindow(d); event.xmotion.same_screen = True;
        event.xmotion.x = x; event.xmotion.y = y; event.xmotion.state = Button1Mask;
        mask = PointerMotionMask;
    } else if (!strcmp(argv[2], "escape")) {
        event.xkey.type = KeyPress; event.xkey.display = d; event.xkey.window = window;
        event.xkey.root = DefaultRootWindow(d); event.xkey.same_screen = True;
        event.xkey.keycode = XKeysymToKeycode(d, XK_Escape); mask = KeyPressMask;
    } else if (!strcmp(argv[2], "down") || !strcmp(argv[2], "up")) {
        event.xbutton.type = !strcmp(argv[2], "down") ? ButtonPress : ButtonRelease;
        event.xbutton.display = d; event.xbutton.window = window; event.xbutton.root = DefaultRootWindow(d);
        event.xbutton.same_screen = True; event.xbutton.button = Button1;
        event.xbutton.x = x; event.xbutton.y = y;
        mask = event.type == ButtonPress ? ButtonPressMask : ButtonReleaseMask;
    } else { XCloseDisplay(d); return 5; }
    XSendEvent(d, window, False, mask, &event); XSync(d, False); XCloseDisplay(d); return 0;
}
