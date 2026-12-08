#include <X11/Xlib.h>
#include <X11/Xatom.h>
#include <X11/Xutil.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <assert.h>

int main(int argc, char **argv) {
    assert(argc == 2);
    Display *d = XOpenDisplay(NULL); assert(d);
    Window root = DefaultRootWindow(d), parent, returned, *children, desktop = None;
    unsigned int count;
    XQueryTree(d, root, &returned, &parent, &children, &count);
    for (unsigned int i = 0; i < count; ++i) {
        Atom name_type; int name_format; unsigned long length, remaining;
        unsigned char *name = NULL;
        XGetWindowProperty(d, children[i], XInternAtom(d, "_NET_WM_NAME", False),
            0, 128, False, AnyPropertyType, &name_type, &name_format, &length, &remaining, &name);
        if (name) {
            if (name_format == 8 && !strcmp((char *)name, "Launcher desktop test")) desktop = children[i];
            XFree(name);
        }
    }
    XFree(children); assert(desktop != None);
    XWindowAttributes a; XGetWindowAttributes(d, desktop, &a);
    assert(a.x == 0 && a.y == 0 && a.width == 1280 && a.height == 800 && a.border_width == 0);
    assert(!a.override_redirect);
    Atom type; int format; unsigned long items, after; unsigned char *data = NULL;
    XGetWindowProperty(d, desktop, XInternAtom(d, "_NET_WM_WINDOW_TYPE", False), 0, 1,
        False, XA_ATOM, &type, &format, &items, &after, &data);
    assert(type == XA_ATOM && format == 32 && items == 1);
    assert(*(Atom *)data == XInternAtom(d, "_NET_WM_WINDOW_TYPE_DESKTOP", False)); XFree(data);
    Atom motif = XInternAtom(d, "_MOTIF_WM_HINTS", False);
    XGetWindowProperty(d, desktop, motif, 0, 5, False, motif, &type, &format, &items, &after, &data);
    assert(items == 5 && ((unsigned long *)data)[0] == 2 && ((unsigned long *)data)[2] == 0); XFree(data);
    Window app = XCreateSimpleWindow(d, root, 400, 180, 400, 300, 0, 0, 0x294f79);
    XMapWindow(d, app); XSync(d, False);
    XQueryTree(d, root, &returned, &parent, &children, &count);
    int desktop_index = -1, app_index = -1;
    for (unsigned int i = 0; i < count; ++i) {
        if (children[i] == desktop) desktop_index = i;
        if (children[i] == app) app_index = i;
    }
    assert(desktop_index >= 0 && app_index > desktop_index); XFree(children);
    XImage *image = XGetImage(d, root, 0, 0, 1280, 800, AllPlanes, ZPixmap); assert(image);
    FILE *file = fopen(argv[1], "wb"); assert(file); fprintf(file, "P6\n1280 800\n255\n");
    for (int y = 0; y < 800; y++) for (int x = 0; x < 1280; x++) {
        unsigned long pixel = XGetPixel(image, x, y);
        fputc((pixel >> 16) & 255, file); fputc((pixel >> 8) & 255, file); fputc(pixel & 255, file);
    }
    fclose(file); XDestroyImage(image); XDestroyWindow(d, app); XCloseDisplay(d);
    puts("PASS: native desktop role, screen bounds, no decorations, application above desktop and X11 screenshot");
    return 0;
}
