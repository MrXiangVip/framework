#include "jni.h"
#include "com_android_wm_XWindow.h"
#include <X11/Xlib.h>
#include <X11/Xutil.h>
#include <X11/Xatom.h>
#include <X11/XKBlib.h>
#include <unistd.h>
#include <stdint.h>
#include <stdlib.h>
#include <limits.h>
#include <locale.h>
#include <time.h>
#include <X11/keysym.h>

typedef struct {
    Display *display;
    Window window;
    GC gc;
    XImage *frame_image;
    Atom delete_window, wm_state, net_wm_state, net_wm_hidden;
    int minimized, desktop, system_ui, inset, fullscreen;
    int64_t inset_check_ms;
    XIM input_method;
    XIC input_context;
    unsigned char *text;
    int text_capacity, focused, im_registered;
    int text_length, text_offset, text_utf8;
    int width, height, destroyed, closing;
} XSurface;

static const long window_events = ExposureMask | StructureNotifyMask | PropertyChangeMask | ButtonPressMask
    | ButtonReleaseMask | PointerMotionMask | FocusChangeMask | KeyPressMask | KeyReleaseMask;

static void input_method_destroyed(XIM method, XPointer client, XPointer data) {
    (void)method; (void)data;
    XSurface *s = (XSurface *)client;
    s->input_context = NULL;
    s->input_method = NULL;
}

static void open_input_method(Display *display, XPointer client, XPointer data) {
    (void)data;
    XSurface *s = (XSurface *)client;
    if (s->closing || s->input_method) return;
    XIM method = XOpenIM(display, NULL, NULL, NULL);
    if (!method) return;
    XIMStyles *styles = NULL;
    XIC context = NULL;
    const XIMStyle wanted[] = { XIMPreeditNothing | XIMStatusNothing, XIMPreeditNone | XIMStatusNone };
    if (!XGetIMValues(method, XNQueryInputStyle, &styles, NULL) && styles) {
        for (unsigned int i = 0; i < sizeof(wanted) / sizeof(wanted[0]) && !context; i++) {
            for (unsigned short j = 0; j < styles->count_styles; j++) {
                if (styles->supported_styles[j] != wanted[i]) continue;
                context = XCreateIC(method, XNInputStyle, wanted[i], XNClientWindow, s->window,
                    XNFocusWindow, s->window, NULL);
                break;
            }
        }
        XFree(styles);
    }
    if (!context) { XCloseIM(method); return; }
    s->input_method = method;
    s->input_context = context;
    XIMCallback destroyed = { (XPointer)s, input_method_destroyed };
    XSetIMValues(method, XNDestroyCallback, &destroyed, NULL);
    long filter_events = 0;
    XGetICValues(context, XNFilterEvents, &filter_events, NULL);
    XSelectInput(display, s->window, window_events | filter_events);
    if (s->focused) XSetICFocus(context);
}

static void fail(JNIEnv *env, const char *message) {
    jclass type = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (type) (*env)->ThrowNew(env, type, message);
}

/* Selection ownership makes reservation disappear automatically on process death. */
static int status_inset(Display *d) {
    if (XGetSelectionOwner(d, XInternAtom(d, "_FRAMEWORK_STATUS_BAR", False)) == None) return 0;
    Atom type; int format; unsigned long count, after; unsigned char *data = NULL;
    int height = 0;
    if (XGetWindowProperty(d, DefaultRootWindow(d), XInternAtom(d, "_FRAMEWORK_STATUS_HEIGHT", False),
            0, 1, False, XA_CARDINAL, &type, &format, &count, &after, &data) == Success &&
            type == XA_CARDINAL && format == 32 && count == 1 && data)
        height = (int)((unsigned long *)data)[0];
    if (data) XFree(data);
    return height > 0 && height < DisplayHeight(d, DefaultScreen(d)) ? height : 0;
}
static void fit_workarea(XSurface *s) {
    Display *d = s->display;
    int top = status_inset(d), sw = DisplayWidth(d, DefaultScreen(d)), sh = DisplayHeight(d, DefaultScreen(d));
    s->inset = top;
    if (s->system_ui) return;
    if (s->desktop || s->fullscreen) { XMoveResizeWindow(d, s->window, 0, top, sw, sh-top); return; }
    Window child; int x, y;
    XTranslateCoordinates(d, s->window, DefaultRootWindow(d), 0, 0, &x, &y, &child);
    int w = s->width > sw ? sw : s->width;
    int h = s->height > sh-top ? sh-top : s->height;
    if (y < top) y = top;
    if (y+h > sh) y = sh-h;
    if (x < 0) x = 0;
    if (x+w > sw) x = sw-w;
    XMoveResizeWindow(d, s->window, x, y, w, h);
}
static void configure_system_ui(XSurface *s) {
    Display *d = s->display; Window root = DefaultRootWindow(d);
    int sw = DisplayWidth(d, DefaultScreen(d));
    XSetWindowAttributes attrs; attrs.override_redirect = True;
    XChangeWindowAttributes(d, s->window, CWOverrideRedirect, &attrs);
    Atom role = XInternAtom(d, "_NET_WM_WINDOW_TYPE_DOCK", False);
    XChangeProperty(d, s->window, XInternAtom(d, "_NET_WM_WINDOW_TYPE", False), XA_ATOM, 32,
        PropModeReplace, (unsigned char *)&role, 1);
    if (s->system_ui == 1) {
        Atom owner = XInternAtom(d, "_FRAMEWORK_STATUS_BAR", False);
        if (XGetSelectionOwner(d, owner) != None && XGetSelectionOwner(d, owner) != s->window) return;
        XSetSelectionOwner(d, owner, s->window, CurrentTime);
        unsigned long height = s->height;
        XChangeProperty(d, root, XInternAtom(d, "_FRAMEWORK_STATUS_HEIGHT", False), XA_CARDINAL,
            32, PropModeReplace, (unsigned char *)&height, 1);
        unsigned long strut[12] = {0}; strut[2] = height; strut[8] = 0; strut[9] = sw-1;
        XChangeProperty(d, s->window, XInternAtom(d, "_NET_WM_STRUT_PARTIAL", False), XA_CARDINAL,
            32, PropModeReplace, (unsigned char *)strut, 12);
        XChangeProperty(d, s->window, XInternAtom(d, "_NET_WM_STRUT", False), XA_CARDINAL,
            32, PropModeReplace, (unsigned char *)strut, 4);
        XMoveResizeWindow(d, s->window, 0, 0, sw, s->height);
    } else {
        XSetSelectionOwner(d, XInternAtom(d, "_FRAMEWORK_SYSTEM_PANEL", False), s->window, CurrentTime);
        XMoveWindow(d, s->window, sw-s->width, status_inset(d));
    }
    XSelectInput(d, root, StructureNotifyMask | SubstructureNotifyMask | PropertyChangeMask);
}

/* Set the desktop role before mapping so a WM never decorates/raises Launcher
 * as an ordinary application. Do not use override_redirect: the WM must manage it. */
static void configure_desktop(XSurface *s, int enabled) {
    s->desktop = enabled;
    Display *d = s->display;
    Window root = DefaultRootWindow(d);
    Atom role = XInternAtom(d, enabled ? "_NET_WM_WINDOW_TYPE_DESKTOP" : "_NET_WM_WINDOW_TYPE_NORMAL", False);
    XChangeProperty(d, s->window, XInternAtom(d, "_NET_WM_WINDOW_TYPE", False),
        XA_ATOM, 32, PropModeReplace, (unsigned char *)&role, 1);
    /* Motif decoration hint also works with older non-EWMH window managers. */
    unsigned long decorations[5] = {2, 0, 0, 0, 0};
    Atom motif = XInternAtom(d, "_MOTIF_WM_HINTS", False);
    if (enabled) {
        XChangeProperty(d, s->window, motif, motif, 32, PropModeReplace,
            (unsigned char *)decorations, 5);
        XWindowAttributes bounds;
        XGetWindowAttributes(d, root, &bounds);
        XMoveResizeWindow(d, s->window, 0, 0, bounds.width, bounds.height);
        s->width = bounds.width; s->height = bounds.height;
        XLowerWindow(d, s->window);
    } else XDeleteProperty(d, s->window, motif);
    XSelectInput(d, root, StructureNotifyMask | PropertyChangeMask);
}

JNIEXPORT void JNICALL Java_com_android_wm_XWindow_nativeDesktop
  (JNIEnv *env, jclass type, jlong handle, jboolean enabled) {
    (void)env; (void)type;
    XSurface *s = (XSurface *)(intptr_t)handle;
    if (!s || s->destroyed || s->closing || s->desktop == !!enabled) return;
    configure_desktop(s, enabled);
    XFlush(s->display);
}

JNIEXPORT jlong JNICALL Java_com_android_wm_XWindow_nativeOpen
  (JNIEnv *env, jclass type, jint width, jint height, jbyteArray title, jboolean desktop, jint system_ui) {
    (void)type;
    if (width <= 0 || height <= 0) { fail(env, "Invalid X11 window size"); return 0; }
    /* The Java object serializes display access; XInitThreads also enables Xlib thread bookkeeping. */
    if (!XInitThreads()) { fail(env, "XInitThreads failed"); return 0; }
    XSurface *s = calloc(1, sizeof(*s));
    if (!s) { fail(env, "Cannot allocate X11 surface"); return 0; }
    s->display = XOpenDisplay(NULL);
    if (!s->display) { free(s); fail(env, "Cannot open X11 display; check DISPLAY"); return 0; }
    if (system_ui == 1 && XGetSelectionOwner(s->display, XInternAtom(s->display, "_FRAMEWORK_STATUS_BAR", False)) != None) {
        XCloseDisplay(s->display); free(s); fail(env, "SystemUI status bar already running"); return 0;
    }
    /* Per-client mode: repeat sends presses only, never a synthetic release that
     * can split across poll batches and briefly clear a game's held-key state. */
    Bool detectable_repeat = False;
    XkbSetDetectableAutoRepeat(s->display, True, &detectable_repeat);
    s->text_capacity = 4096;
    s->text = malloc((size_t)s->text_capacity);
    if (!s->text) { XCloseDisplay(s->display); free(s); fail(env, "Cannot allocate input buffer"); return 0; }
    int screen = DefaultScreen(s->display);
    s->width = width; s->height = height; s->system_ui = system_ui;
    s->window = XCreateSimpleWindow(s->display, RootWindow(s->display, screen),
        0, 0, (unsigned)width, (unsigned)height, 0,
        BlackPixel(s->display, screen), WhitePixel(s->display, screen));
    s->gc = XCreateGC(s->display, s->window, 0, NULL);
    s->wm_state = XInternAtom(s->display, "WM_STATE", False);
    s->net_wm_state = XInternAtom(s->display, "_NET_WM_STATE", False);
    s->net_wm_hidden = XInternAtom(s->display, "_NET_WM_STATE_HIDDEN", False);
    s->delete_window = XInternAtom(s->display, "WM_DELETE_WINDOW", False);
    XSetWMProtocols(s->display, s->window, &s->delete_window, 1);
    /* Standard UTF-8 (not JNI modified UTF-8) also preserves supplementary characters. */
    Atom utf8 = XInternAtom(s->display, "UTF8_STRING", False);
    jsize title_length = title ? (*env)->GetArrayLength(env, title) : 0;
    jbyte *title_bytes = title ? (*env)->GetByteArrayElements(env, title, NULL) : NULL;
    if (title && !title_bytes) {
        XFreeGC(s->display, s->gc); XDestroyWindow(s->display, s->window);
        free(s->text); XCloseDisplay(s->display); free(s); return 0;
    }
    const unsigned char *name = title_bytes ? (const unsigned char *)title_bytes
        : (const unsigned char *)"Framework";
    int name_length = title_bytes ? title_length : 9;
    Atom name_properties[] = { XA_WM_NAME, XA_WM_ICON_NAME,
        XInternAtom(s->display, "_NET_WM_NAME", False),
        XInternAtom(s->display, "_NET_WM_ICON_NAME", False) };
    for (unsigned int i = 0; i < sizeof(name_properties) / sizeof(name_properties[0]); i++)
        XChangeProperty(s->display, s->window, name_properties[i], utf8, 8,
            PropModeReplace, name, name_length);
    if (title_bytes) (*env)->ReleaseByteArrayElements(env, title, title_bytes, JNI_ABORT);
    XSelectInput(s->display, s->window, window_events);
    /* Let window managers and integration checks associate the window with its application process. */
    unsigned long pid = (unsigned long)getpid();
    Atom pid_property = XInternAtom(s->display, "_NET_WM_PID", False);
    XChangeProperty(s->display, s->window, pid_property, XA_CARDINAL, 32,
        PropModeReplace, (unsigned char *)&pid, 1);
    setlocale(LC_CTYPE, "");
    XSetLocaleModifiers("");
    s->im_registered = XRegisterIMInstantiateCallback(s->display, NULL, NULL, NULL,
        open_input_method, (XPointer)s);
    open_input_method(s->display, (XPointer)s, NULL);
    if (desktop) configure_desktop(s, 1);
    if (system_ui) configure_system_ui(s);
    else { XSelectInput(s->display, DefaultRootWindow(s->display), StructureNotifyMask | PropertyChangeMask); fit_workarea(s); }
    XMapWindow(s->display, s->window);
    if (desktop) XLowerWindow(s->display, s->window);
    if (system_ui) XRaiseWindow(s->display, s->window);
    if (system_ui == 2) XSetInputFocus(s->display, s->window, RevertToPointerRoot, CurrentTime);
    XFlush(s->display);
    return (jlong)(intptr_t)s;
}

/* Read WM-owned state, never infer minimization from focus or unmapping alone.
 * Unknown/deleted/malformed properties leave the previous state unchanged. */
static int read_minimized(XSurface *s) {
    Atom type = None;
    int format = 0, result = -1;
    unsigned long count = 0, after = 0;
    unsigned char *data = NULL;
    if (XGetWindowProperty(s->display, s->window, s->wm_state, 0, 2, False,
            s->wm_state, &type, &format, &count, &after, &data) == Success &&
            type == s->wm_state && format == 32 && count >= 2 && data) {
        unsigned long state = ((unsigned long *)data)[0];
        if (state == IconicState) result = 1;
        else if (state == NormalState) result = 0;
        else if (state == WithdrawnState) { XFree(data); return -1; }
    }
    if (data) XFree(data);
    if (result >= 0) return result;
    data = NULL;
    /* EWMH fallback for hosts that do not expose ICCCM WM_STATE. */
    if (XGetWindowProperty(s->display, s->window, s->net_wm_state, 0, 1024, False,
            XA_ATOM, &type, &format, &count, &after, &data) == Success &&
            type == XA_ATOM && format == 32 && after == 0) {
        result = 0;
        for (unsigned long i = 0; data && i < count; i++) {
            if (((Atom *)data)[i] == s->net_wm_hidden) { result = 1; break; }
        }
    }
    if (data) XFree(data);
    return result;
}

JNIEXPORT jintArray JNICALL Java_com_android_wm_XWindow_nativePoll
  (JNIEnv *env, jclass type, jlong handle) {
    (void)type;
    XSurface *s = (XSurface *)(intptr_t)handle;
    /* Keep every press/release in order; replacing a batch with the latest state loses clicks. */
    struct timespec now; clock_gettime(CLOCK_MONOTONIC, &now);
    int64_t ms = (int64_t)now.tv_sec * 1000 + now.tv_nsec / 1000000;
    if (!s->system_ui && ms - s->inset_check_ms >= 200) {
        s->inset_check_ms = ms;
        if (status_inset(s->display) != s->inset) { fit_workarea(s); XFlush(s->display); }
    }
    jint values[3 * 256];
    int count = 0;
    if (s->closing) {
        values[count++] = 2; values[count++] = s->width; values[count++] = s->height;
    }
    while (!s->closing && count < 3 * 256 && (s->text_offset < s->text_length || XPending(s->display))) {
        if (s->text_offset < s->text_length) {
            unsigned int code = s->text[s->text_offset++];
            if (s->text_utf8 && code >= 0xc0) {
                int extra = code < 0xe0 ? 1 : code < 0xf0 ? 2 : 3;
                code &= extra == 1 ? 0x1f : extra == 2 ? 0x0f : 0x07;
                while (extra-- > 0 && s->text_offset < s->text_length)
                    code = (code << 6) | (s->text[s->text_offset++] & 0x3f);
            }
            if (code >= 32 && code != 127 && code <= 0x10ffff) {
                values[count++] = 7; values[count++] = (jint)code; values[count++] = 0;
            }
            continue;
        }
        XEvent event;
        int kind = 0, x = 0, y = 0;
        XNextEvent(s->display, &event);
        if (event.type == FocusIn) { s->focused = 1; if (s->input_context) XSetICFocus(s->input_context); }
        if (event.type == FocusOut) { s->focused = 0; if (s->input_context) XUnsetICFocus(s->input_context); }
        if (XFilterEvent(&event, None)) continue;
        if (event.type == KeyPress) {
            KeySym symbol = NoSymbol;
            int length;
            s->text_utf8 = s->input_context != NULL;
            if (s->input_context) {
                Status status;
                length = Xutf8LookupString(s->input_context, &event.xkey,
                    (char *)s->text, s->text_capacity, &symbol, &status);
                if (status == XBufferOverflow && length > 0 && length <= 1024 * 1024) {
                    unsigned char *grown = realloc(s->text, (size_t)length + 1);
                    if (grown) {
                        s->text = grown; s->text_capacity = length + 1;
                        length = Xutf8LookupString(s->input_context, &event.xkey,
                            (char *)s->text, s->text_capacity, &symbol, &status);
                    }
                }
                if (status != XLookupChars && status != XLookupBoth) length = 0;
                if (status != XLookupKeySym && status != XLookupBoth) symbol = NoSymbol;
                /* A committed string is text, not an Enter command to send a chat. */
                if (length > 0 && symbol == XK_Return && !(length == 1 && (s->text[0] == '\r' || s->text[0] == '\n'))) symbol = NoSymbol;
            } else length = XLookupString(&event.xkey, (char *)s->text, s->text_capacity, &symbol, NULL);
            s->text_offset = 0;
            s->text_length = event.xkey.state & (ControlMask | Mod1Mask) ? 0 : length;
            if (symbol != NoSymbol) { kind = 8; x = (int)symbol; y = (int)event.xkey.state; }
        }
        if (event.type == KeyRelease) {
            /* Traditional X11 auto-repeat emits release/press pairs; the key remains held. */
            int repeat = 0;
            if (XPending(s->display)) {
                XEvent next;
                XPeekEvent(s->display, &next);
                repeat = next.type == KeyPress && next.xkey.keycode == event.xkey.keycode
                    && next.xkey.time == event.xkey.time;
            }
            if (!repeat) {
                KeySym symbol = XLookupKeysym(&event.xkey, 0);
                if (symbol != NoSymbol) { kind = 9; x = (int)symbol; y = (int)event.xkey.state; }
            }
        }
        if (event.type == Expose && event.xexpose.window == s->window) { kind = 1; x = s->width; y = s->height; }
        if (s->system_ui && ((event.type == MapNotify && event.xmap.window != s->window) ||
                (event.type == ConfigureNotify && event.xconfigure.event == DefaultRootWindow(s->display) &&
                 event.xconfigure.window != s->window && event.xconfigure.window != DefaultRootWindow(s->display)))) {
            Window other = event.type == MapNotify ? event.xmap.window : event.xconfigure.window;
            Window bar = XGetSelectionOwner(s->display, XInternAtom(s->display, "_FRAMEWORK_STATUS_BAR", False));
            Window panel = XGetSelectionOwner(s->display, XInternAtom(s->display, "_FRAMEWORK_SYSTEM_PANEL", False));
            if (other != bar && other != panel) { XRaiseWindow(s->display, s->window); XFlush(s->display); }
        }
        if (event.type == ConfigureNotify && event.xconfigure.window == DefaultRootWindow(s->display)) {
            if (s->system_ui) { configure_system_ui(s); XFlush(s->display); }
            else if (s->desktop) {
                XMoveResizeWindow(s->display, s->window, 0, 0,
                    event.xconfigure.width, event.xconfigure.height - status_inset(s->display));
                XMoveWindow(s->display, s->window, 0, status_inset(s->display));
                XFlush(s->display);
            }
            continue;
        }
        if (event.type == ConfigureNotify && event.xconfigure.window == s->window) {
            s->width = event.xconfigure.width; s->height = event.xconfigure.height;
            kind = 1; x = s->width; y = s->height;
        }
        /* Preserve legacy left-click/drag kinds; add wheel, right button and hover. */
        if (event.type == ButtonPress || event.type == ButtonRelease) {
            if (event.xbutton.button == Button1) kind = event.type == ButtonPress ? 3 : 4;
            else if (event.xbutton.button == Button3) kind = event.type == ButtonPress ? 11 : 12;
            else if (event.type == ButtonPress && event.xbutton.button == Button4) kind = 10;
            else if (event.type == ButtonPress && event.xbutton.button == Button5) kind = 14;
            x = event.xbutton.x; y = event.xbutton.y;
        }
        if (event.type == MotionNotify) {
            kind = event.xmotion.state & Button3Mask ? 15 : event.xmotion.state & Button1Mask ? 5 : 13;
            x = event.xmotion.x; y = event.xmotion.y;
        }
        if (event.type == FocusOut) kind = 6;
        if ((event.type == PropertyNotify && event.xproperty.window == s->window &&
                (event.xproperty.atom == s->wm_state || event.xproperty.atom == s->net_wm_state)) ||
                (event.type == MapNotify && event.xmap.window == s->window) ||
                (event.type == UnmapNotify && event.xunmap.window == s->window)) {
            int minimized = read_minimized(s);
            if (minimized >= 0 && minimized != s->minimized) {
                s->minimized = minimized;
                kind = 16; x = minimized; y = 0;
            }
        }
        if (event.type == ClientMessage && (Atom)event.xclient.data.l[0] == s->delete_window) s->closing = 1;
        if (event.type == DestroyNotify && event.xdestroywindow.window == s->window) { s->destroyed = 1; s->closing = 1; }
        if (s->closing) { kind = 2; x = s->width; y = s->height; }
        /* Pack pointer modifiers above the legacy kind byte; keyboard batches keep their existing format. */
        if ((event.type == ButtonPress || event.type == ButtonRelease || event.type == MotionNotify) && kind)
            kind |= ((event.type == MotionNotify ? event.xmotion.state : event.xbutton.state) & 0xff) << 8;
        if (kind) { values[count++] = kind; values[count++] = x; values[count++] = y; }
    }
    jintArray result = (*env)->NewIntArray(env, count);
    if (result && count) (*env)->SetIntArrayRegion(env, result, 0, count, values);
    return result;
}

/* Convert Java RGB to the server visual's pixel masks instead of assuming byte order/depth. */
static unsigned long component(unsigned int value, unsigned long mask) {
    if (!mask) return 0;
    unsigned shift = 0;
    while (!(mask & 1)) { mask >>= 1; shift++; }
    return (((unsigned long)value * mask / 255) << shift);
}

/* Common TrueColor images can be filled a scanline at a time without XPutPixel calls.
 * Keep the general path for other masks, packed formats and opposite byte orders. */
static void copy_frame_pixels(XImage *image, const jint *data, int width, int height) {
    const uint32_t endian = 1;
    const int native_order = *(const unsigned char *)&endian ? LSBFirst : MSBFirst;
    if (image->format == ZPixmap && image->xoffset == 0 && image->bits_per_pixel == 32
            && image->byte_order == native_order && image->bytes_per_line % 4 == 0
            && image->red_mask == 0xff0000 && image->green_mask == 0xff00 && image->blue_mask == 0xff) {
        for (int y = 0; y < height; y++) {
            uint32_t *row = (uint32_t *)(void *)(image->data + (size_t)y * image->bytes_per_line);
            const jint *source = data + (size_t)y * width;
            for (int x = 0; x < width; x++) row[x] = (uint32_t)source[x] & 0xffffffu;
        }
        return;
    }
    for (int y = 0; y < height; y++) {
        for (int x = 0; x < width; x++) {
            unsigned int rgb = (unsigned int)data[y * width + x];
            unsigned long pixel = component((rgb >> 16) & 255, image->red_mask)
                | component((rgb >> 8) & 255, image->green_mask)
                | component(rgb & 255, image->blue_mask);
            XPutPixel(image, x, y, pixel);
        }
    }
}

/* Keep the previous buffer if allocating its replacement fails. */
static XImage *ensure_frame_image(JNIEnv *env, XSurface *s, int width, int height) {
    if (s->frame_image && s->frame_image->width == width && s->frame_image->height == height)
        return s->frame_image;
    int screen = DefaultScreen(s->display);
    XImage *image = XCreateImage(s->display, DefaultVisual(s->display, screen),
        (unsigned)DefaultDepth(s->display, screen), ZPixmap, 0, NULL,
        (unsigned)width, (unsigned)height, 32, 0);
    if (!image) { fail(env, "XCreateImage failed"); return NULL; }
    if (image->bytes_per_line <= 0 || (size_t)height > SIZE_MAX / (size_t)image->bytes_per_line) {
        XDestroyImage(image); fail(env, "Invalid X11 image size"); return NULL;
    }
    image->data = calloc((size_t)image->bytes_per_line, (size_t)height);
    if (!image->data) { XDestroyImage(image); fail(env, "Cannot allocate X11 image"); return NULL; }
    if (s->frame_image) XDestroyImage(s->frame_image);
    s->frame_image = image;
    return image;
}

JNIEXPORT void JNICALL Java_com_android_wm_XWindow_nativePresent
  (JNIEnv *env, jclass type, jlong handle, jintArray pixels, jint width, jint height) {
    (void)type;
    XSurface *s = (XSurface *)(intptr_t)handle;
    if (s->closing || s->destroyed) return;
    if (!pixels || width <= 0 || height <= 0 || width > INT_MAX / height
            || (*env)->GetArrayLength(env, pixels) < width * height) {
        fail(env, "Invalid X11 frame buffer"); return;
    }
    XImage *image = ensure_frame_image(env, s, width, height);
    if (!image) return;
    jint *data = (*env)->GetIntArrayElements(env, pixels, NULL);
    if (!data) return;
    copy_frame_pixels(image, data, width, height);
    (*env)->ReleaseIntArrayElements(env, pixels, data, JNI_ABORT);
    XPutImage(s->display, s->window, s->gc, image, 0, 0, 0, 0, (unsigned)width, (unsigned)height);
    XFlush(s->display);
    /* Ordinary XPutImage consumes the source synchronously, so the next frame can reuse it. */
}

JNIEXPORT void JNICALL Java_com_android_wm_XWindow_nativeClose
  (JNIEnv *env, jclass type, jlong handle) {
    (void)env; (void)type;
    XSurface *s = (XSurface *)(intptr_t)handle;
    s->closing = 1;
    if (s->system_ui == 1 && XGetSelectionOwner(s->display, XInternAtom(s->display, "_FRAMEWORK_STATUS_BAR", False)) == s->window) {
        XSetSelectionOwner(s->display, XInternAtom(s->display, "_FRAMEWORK_STATUS_BAR", False), None, CurrentTime);
        XDeleteProperty(s->display, DefaultRootWindow(s->display), XInternAtom(s->display, "_FRAMEWORK_STATUS_HEIGHT", False));
    }
    if (s->im_registered) XUnregisterIMInstantiateCallback(s->display, NULL, NULL, NULL,
        open_input_method, (XPointer)s);
    if (s->input_context) XDestroyIC(s->input_context);
    if (s->input_method) XCloseIM(s->input_method);
    if (s->frame_image) XDestroyImage(s->frame_image);
    XFreeGC(s->display, s->gc);
    if (!s->destroyed) XDestroyWindow(s->display, s->window);
    XCloseDisplay(s->display);
    free(s->text);
    free(s);
}

/* Display bounds are logical X11 pixels; desktop panels/insets are not subtracted yet. */
JNIEXPORT jintArray JNICALL Java_com_android_wm_XWindow_getDisplaySize
  (JNIEnv *env, jclass type) {
    (void)type;
    if (!XInitThreads()) { fail(env, "XInitThreads failed"); return NULL; }
    Display *display = XOpenDisplay(NULL);
    if (!display) { fail(env, "Cannot open X11 display; check DISPLAY"); return NULL; }
    int screen = DefaultScreen(display);
    jint size[2] = { DisplayWidth(display, screen), DisplayHeight(display, screen) };
    XCloseDisplay(display);
    jintArray result = (*env)->NewIntArray(env, 2);
    if (result) (*env)->SetIntArrayRegion(env, result, 0, 2, size);
    return result;
}

JNIEXPORT void JNICALL Java_com_android_wm_XWindow_nativeResize
  (JNIEnv *env, jclass type, jlong handle, jint width, jint height) {
    (void)type;
    XSurface *s = (XSurface *)(intptr_t)handle;
    if (!s || s->destroyed || s->closing) return;
    if (width <= 0 || height <= 0) { fail(env, "Invalid X11 window size"); return; }
    int top = status_inset(s->display);
    if (top && !s->system_ui) {
        int screen = DefaultScreen(s->display);
        if (width > DisplayWidth(s->display, screen)) width = DisplayWidth(s->display, screen);
        if (height > DisplayHeight(s->display, screen)-top) height = DisplayHeight(s->display, screen)-top;
    }
    XResizeWindow(s->display, s->window, (unsigned)width, (unsigned)height);
    XFlush(s->display);
}

/* Ask the desktop window manager to enter/leave EWMH fullscreen. */
JNIEXPORT void JNICALL Java_com_android_wm_XWindow_nativeFullscreen
  (JNIEnv *env, jclass type, jlong handle, jboolean enabled) {
    (void)env; (void)type;
    XSurface *s = (XSurface *)(intptr_t)handle;
    if (!s || s->destroyed || s->closing) return;
    s->fullscreen = enabled;
    if (enabled && status_inset(s->display) > 0 && !s->system_ui) {
        int top = status_inset(s->display), screen = DefaultScreen(s->display);
        XMoveResizeWindow(s->display, s->window, 0, top, DisplayWidth(s->display, screen), DisplayHeight(s->display, screen)-top);
        XFlush(s->display); return;
    }
    XEvent event = {0};
    event.type = ClientMessage;
    event.xclient.window = s->window;
    event.xclient.message_type = XInternAtom(s->display, "_NET_WM_STATE", False);
    event.xclient.format = 32;
    event.xclient.data.l[0] = enabled ? 1 : 0;
    event.xclient.data.l[1] = XInternAtom(s->display, "_NET_WM_STATE_FULLSCREEN", False);
    event.xclient.data.l[3] = 1;
    XSendEvent(s->display, DefaultRootWindow(s->display), False,
        SubstructureRedirectMask | SubstructureNotifyMask, &event);
    XFlush(s->display);
}
