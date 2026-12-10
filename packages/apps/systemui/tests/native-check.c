#include <X11/Xlib.h>
#include <X11/Xutil.h>
#include <X11/Xatom.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
static Display *d;
static Window find(const char *name) {
    Window root, parent, *children = NULL; unsigned int count;
    XQueryTree(d, DefaultRootWindow(d), &root, &parent, &children, &count);
    Window found = None;
    for (unsigned int i=0;i<count;i++) {
        unsigned char *title=NULL; Atom type; int format; unsigned long length, after;
        XGetWindowProperty(d,children[i],XInternAtom(d,"_NET_WM_NAME",False),0,128,False,AnyPropertyType,&type,&format,&length,&after,&title);
        if (title && !strcmp((char *)title,name)) found=children[i];
        if(title) XFree(title);
    }
    if(children) XFree(children);
    return found;
}
#define CHECK(c) do { if(!(c)) { fprintf(stderr,"FAIL line %d: %s\n",__LINE__,#c); exit(1); } } while(0)
int main(int argc, char **argv) {
    d=XOpenDisplay(NULL); CHECK(d); CHECK(argc>=2);
    Window bar=find("Framework SystemUI"), panel=find("Framework Quick Panel"), app=find("SystemUI test app"), desktop=find("SystemUI test desktop");
    XWindowAttributes a;
    if(!strcmp(argv[1],"released")) {
        CHECK(XGetSelectionOwner(d,XInternAtom(d,"_FRAMEWORK_STATUS_BAR",False))==None);
        CHECK(XGetWindowAttributes(d,desktop,&a)); CHECK(a.y==0 && a.height==800);
    } else {
        CHECK(bar); CHECK(XGetWindowAttributes(d,bar,&a)); CHECK(a.x==0 && a.y==0 && a.width==1280 && a.height==32 && a.override_redirect);
        CHECK(XGetSelectionOwner(d,XInternAtom(d,"_FRAMEWORK_STATUS_BAR",False))==bar);
        CHECK(XGetWindowAttributes(d,app,&a)); CHECK(a.y>=32 && a.height<=768);
        CHECK(XGetWindowAttributes(d,desktop,&a)); CHECK(a.y==32 && a.height==768);
        if(!strcmp(argv[1],"panel")) { CHECK(panel); CHECK(XGetWindowAttributes(d,panel,&a)); CHECK(a.x==860 && a.y==32 && a.width==420); }
        if(!strcmp(argv[1],"closed")) CHECK(!panel);
    }
    if(argc>2) {
        Window target=!strcmp(argv[2],"bar")?bar:panel; CHECK(target);
        XEvent e; memset(&e,0,sizeof(e)); e.xbutton.display=d; e.xbutton.window=target;
        e.xbutton.button=1; e.xbutton.x=100; e.xbutton.y=!strcmp(argv[2],"settings")?130:15;
        e.type=ButtonPress; XSendEvent(d,target,False,ButtonPressMask,&e);
        e.type=ButtonRelease; XSendEvent(d,target,False,ButtonReleaseMask,&e); XFlush(d);
    }
    if(!strcmp(argv[1],"panel")) {
        XImage *im=XGetImage(d,DefaultRootWindow(d),0,0,1280,800,AllPlanes,ZPixmap); CHECK(im);
        FILE *f=fopen("out/systemui-tests/desktop.ppm","wb"); CHECK(f); fprintf(f,"P6\n1280 800\n255\n");
        for(int y=0;y<800;y++) for(int x=0;x<1280;x++) { unsigned long p=XGetPixel(im,x,y); fputc((p>>16)&255,f); fputc((p>>8)&255,f); fputc(p&255,f); }
        fclose(f); XDestroyImage(im);
    }
    XCloseDisplay(d); return 0;
}
