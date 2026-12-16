#include "../../base/com/android/CameraV4l2.c"
#include <assert.h>
int main(void) {
    assert((rgb(16,128,128) & 0xffffff) == 0);
    assert((rgb(235,128,128) & 0xffffff) == 0xffffff);
    assert((rgb(81,90,240) & 0xff0000) >= 0xfe0000);
    assert(clamp(-1) == 0 && clamp(256) == 255);
    puts("V4L2 YUYV conversion tests passed");
    return 0;
}
