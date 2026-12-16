#include <jni.h>
#include <linux/videodev2.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/file.h>
#include <fcntl.h>
#include <unistd.h>
#include <poll.h>
#include <errno.h>
#include <stdint.h>
#include <stdlib.h>
#include <stdio.h>
#include <string.h>

#define WIDTH 640
#define HEIGHT 480
struct camera {
    int fd, streaming;
    unsigned count, stride;
    struct { void *data; size_t length; } buffers[4];
};
static int xioctl(int fd, unsigned long request, void *arg) {
    int result;
    do { result = ioctl(fd, request, arg); } while (result < 0 && errno == EINTR);
    return result;
}
static void fail(JNIEnv *env, const char *operation) {
    char message[256];
    snprintf(message, sizeof(message), "%s: %s", operation, strerror(errno));
    (*env)->ThrowNew(env, (*env)->FindClass(env, "java/io/IOException"), message);
}
static void release(struct camera *c) {
    if (!c) return;
    if (c->streaming) { enum v4l2_buf_type type = V4L2_BUF_TYPE_VIDEO_CAPTURE; xioctl(c->fd, VIDIOC_STREAMOFF, &type); }
    for (unsigned i = 0; i < c->count; i++)
        if (c->buffers[i].data != MAP_FAILED && c->buffers[i].data)
            munmap(c->buffers[i].data, c->buffers[i].length);
    if (c->fd >= 0) close(c->fd);
    free(c);
}
JNIEXPORT jlong JNICALL Java_com_android_server_camera_V4l2CameraHal_nativeOpen(JNIEnv *env, jclass cls, jstring path) {
    (void)cls;
    struct camera *c = calloc(1, sizeof(*c));
    if (!c) { errno = ENOMEM; fail(env, "Allocate camera"); return 0; }
    c->fd = -1;
    const char *device = (*env)->GetStringUTFChars(env, path, NULL);
    if (!device) { release(c); return 0; }
    c->fd = open(device, O_RDWR | O_NONBLOCK | O_CLOEXEC);
    (*env)->ReleaseStringUTFChars(env, path, device);
    if (c->fd < 0) goto error;
    if (flock(c->fd, LOCK_EX | LOCK_NB) < 0) goto error;
    struct v4l2_capability cap = {0};
    if (xioctl(c->fd, VIDIOC_QUERYCAP, &cap) < 0) goto error;
    unsigned caps = cap.capabilities & V4L2_CAP_DEVICE_CAPS ? cap.device_caps : cap.capabilities;
    if (!(caps & V4L2_CAP_VIDEO_CAPTURE) || !(caps & V4L2_CAP_STREAMING)) { errno = ENOTSUP; goto error; }
    struct v4l2_format fmt = {0}; fmt.type = V4L2_BUF_TYPE_VIDEO_CAPTURE;
    fmt.fmt.pix.width = WIDTH; fmt.fmt.pix.height = HEIGHT;
    fmt.fmt.pix.pixelformat = V4L2_PIX_FMT_YUYV; fmt.fmt.pix.field = V4L2_FIELD_ANY;
    if (xioctl(c->fd, VIDIOC_S_FMT, &fmt) < 0) goto error;
    if (fmt.fmt.pix.width != WIDTH || fmt.fmt.pix.height != HEIGHT || fmt.fmt.pix.pixelformat != V4L2_PIX_FMT_YUYV) {
        errno = ENOTSUP; goto error;
    }
    c->stride = fmt.fmt.pix.bytesperline;
    if (c->stride < WIDTH * 2 || c->stride > 1024 * 1024) { errno = EINVAL; goto error; }
    struct v4l2_requestbuffers req = {0}; req.count = 4; req.type = fmt.type; req.memory = V4L2_MEMORY_MMAP;
    if (xioctl(c->fd, VIDIOC_REQBUFS, &req) < 0) goto error;
    if (!req.count || req.count > 4) { errno = ENOTSUP; goto error; }
    c->count = req.count;
    for (unsigned i = 0; i < c->count; i++) {
        struct v4l2_buffer b = {0}; b.type = fmt.type; b.memory = V4L2_MEMORY_MMAP; b.index = i;
        if (xioctl(c->fd, VIDIOC_QUERYBUF, &b) < 0) goto error;
        if (b.length < (size_t)c->stride * HEIGHT) { errno = EINVAL; goto error; }
        c->buffers[i].length = b.length;
        c->buffers[i].data = mmap(NULL, b.length, PROT_READ | PROT_WRITE, MAP_SHARED, c->fd, b.m.offset);
        if (c->buffers[i].data == MAP_FAILED) goto error;
        if (xioctl(c->fd, VIDIOC_QBUF, &b) < 0) goto error;
    }
    enum v4l2_buf_type type = V4L2_BUF_TYPE_VIDEO_CAPTURE;
    if (xioctl(c->fd, VIDIOC_STREAMON, &type) < 0) goto error;
    c->streaming = 1;
    return (jlong)(intptr_t)c;
error:
    fail(env, "Open V4L2 camera (requires 640x480 YUYV streaming)"); release(c); return 0;
}
static int clamp(int x) { return x < 0 ? 0 : x > 255 ? 255 : x; }
static jint rgb(int y, int u, int v) {
    int c = y - 16, d = u - 128, e = v - 128;
    return (jint)(0xff000000u | (unsigned)clamp((298*c+409*e+128)>>8)<<16 |
        (unsigned)clamp((298*c-100*d-208*e+128)>>8)<<8 | (unsigned)clamp((298*c+516*d+128)>>8));
}
JNIEXPORT jintArray JNICALL Java_com_android_server_camera_V4l2CameraHal_nativeRead(JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    struct camera *c = (struct camera *)(intptr_t)handle;
    if (!c) { errno = EBADF; fail(env, "Camera closed"); return NULL; }
    struct pollfd p = {c->fd, POLLIN, 0};
    int ready = poll(&p, 1, 3000);
    if (ready <= 0 || !(p.revents & POLLIN)) { if (!ready) errno = ETIMEDOUT; else if (ready > 0) errno = EIO; fail(env, "Wait for camera frame"); return NULL; }
    struct v4l2_buffer b = {0}; b.type = V4L2_BUF_TYPE_VIDEO_CAPTURE; b.memory = V4L2_MEMORY_MMAP;
    if (xioctl(c->fd, VIDIOC_DQBUF, &b) < 0) { fail(env, "Read camera frame"); return NULL; }
    if (b.index >= c->count || b.bytesused < (size_t)c->stride * (HEIGHT-1) + WIDTH*2 ||
            b.bytesused > c->buffers[b.index].length || (b.flags & V4L2_BUF_FLAG_ERROR)) {
        errno = EIO; fail(env, "Invalid camera buffer"); return NULL;
    }
    jintArray result = (*env)->NewIntArray(env, WIDTH * HEIGHT);
    if (!result) return NULL;
    jint *pixels = (*env)->GetIntArrayElements(env, result, NULL);
    if (!pixels) return NULL;
    for (int y = 0; y < HEIGHT; y++) {
        unsigned char *row = (unsigned char *)c->buffers[b.index].data + y*c->stride;
        for (int x = 0; x < WIDTH; x += 2) {
            pixels[y*WIDTH+x] = rgb(row[x*2], row[x*2+1], row[x*2+3]);
            pixels[y*WIDTH+x+1] = rgb(row[x*2+2], row[x*2+1], row[x*2+3]);
        }
    }
    (*env)->ReleaseIntArrayElements(env, result, pixels, 0);
    if (xioctl(c->fd, VIDIOC_QBUF, &b) < 0) { fail(env, "Requeue camera frame"); return NULL; }
    return result;
}
JNIEXPORT void JNICALL Java_com_android_server_camera_V4l2CameraHal_nativeClose(JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls; release((struct camera *)(intptr_t)handle);
}
