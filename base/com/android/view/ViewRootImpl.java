package com.android.view;

import com.android.content.Context;
import com.android.graphics.Canvas;
import com.android.wm.XWindow;
//import com.android.wm.WindowManagerService;
import java.awt.image.BufferedImage;
import java.util.Objects;

/** Coordinates a View tree, software frames and an X11 surface on the UI thread. */
public class ViewRootImpl implements ViewParent, AutoCloseable {
    private View mView;
    private Window.Callback mWindowCallback;
    private boolean mMinimized;

    void setWindowCallback(Window.Callback callback) { mWindowCallback = callback; }
    private final Choreographer mChoreographer;
    private XWindow mWindow;
    private Surface mSurface;
    private final FrameTimings mFrameTimings=(Boolean.getBoolean("framework.render.profile") || Boolean.getBoolean("framework.render.trace"))?new FrameTimings():null;
    private int mWidth, mHeight;
    private boolean mWindowSizeDirty = true;
    private boolean mTraversalScheduled, mClosed;
    private long mFrameRequestNanos;
    public final WindowManager.LayoutParams mWindowAttributes = new WindowManager.LayoutParams();

    public ViewRootImpl(Context context, int display) { this(context, display, false); }
    public ViewRootImpl(Context context, int display, boolean useSfChoreographer) {
        mChoreographer = Choreographer.getInstance();
    }
    public void setView(View view, WindowManager.LayoutParams attrs, View panelParentView, int userId) {
        if (mView != null) throw new IllegalStateException("ViewRoot already attached");
        Objects.requireNonNull(view, "view");
        if (view.mParent != null) throw new IllegalStateException("View already attached");
        mView = view;
        mView.mParent = this;
        if (attrs != null) {
            mWindowAttributes.width = attrs.width;
            mWindowAttributes.height = attrs.height;
            mWindowAttributes.fullscreen = attrs.fullscreen;
            mWindowAttributes.desktop = attrs.desktop;
            mWindowAttributes.systemUi = attrs.systemUi;
            mWindowAttributes.setTitle(attrs.getTitle());

        }
//      1. 计算窗口大小
        resolveWindowSize();
//      1.创建窗口
        if (mWindow == null) {
            mWindow = new XWindow(mWidth, mHeight, mWindowAttributes.getTitle(), mWindowAttributes.desktop, mWindowAttributes.systemUi);
            mSurface = new Surface(mWindow, mWidth, mHeight);
        }
        mWindow.setFullscreen(mWindowAttributes.fullscreen && !mWindowAttributes.desktop);
//      2.将图像画到窗口上
        requestLayout();

//      3.注册事件接收
        mWindow.registeListener( new XWindow.Listener() {
            @Override public void onEvent(int width, int height, boolean closed) {
                if (closed) { WindowManagerGlobal.getInstance().removeView(mView); close(); return; }
                mWidth = Math.max(1, width); mHeight = Math.max(1, height);
                if (mSurface != null) mSurface.resize(mWidth, mHeight);
                scheduleTraversals();
            }
            @Override public void onMinimizedChanged(boolean minimized) {
                if (mClosed || mMinimized == minimized) return;
                mMinimized = minimized;
                if (minimized) {
                    cancelTraversal();
                    mView.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_CANCEL, 0, 0));
                }
                if (mWindowCallback != null) mWindowCallback.onWindowMinimizedChanged(minimized);
                if (!minimized) scheduleTraversals();
            }
            @Override public void onKeyInput(KeyEvent event) {
                if (!mMinimized) mView.dispatchKeyEvent(event);
            }
            @Override public void onInput(MotionEvent event) {
                if (mMinimized) return;
                // A resize and press may arrive in the same native batch.
                if (mView.getWidth() != mWidth || mView.getHeight() != mHeight) {
                    mView.measure(View.MeasureSpec.makeMeasureSpec(mWidth, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(mHeight, View.MeasureSpec.EXACTLY));
                    mView.layout(0, 0, mWidth, mHeight);
                }
                mView.dispatchTouchEvent(event);
            }
        } );
    }
    public void setLayoutParams(WindowManager.LayoutParams attrs) {
        if (attrs.systemUi != mWindowAttributes.systemUi)
            throw new IllegalArgumentException("SystemUI role must be set before attaching the window");
        mWindowAttributes.width = attrs.width;
        mWindowAttributes.height = attrs.height;
        mWindowAttributes.fullscreen = attrs.fullscreen;
        mWindowAttributes.desktop = attrs.desktop;
            mWindowAttributes.systemUi = attrs.systemUi;
        mWindowAttributes.x = attrs.x;
        mWindowAttributes.y = attrs.y;
        mWindowAttributes.setTitle(attrs.getTitle());
        if (mWindow != null) {
            mWindow.setDesktop(attrs.desktop);
            mWindow.setFullscreen(attrs.fullscreen && !attrs.desktop);
        }
        requestLayout();
    }
    private void resolveWindowSize() {
        int[] display = XWindow.getDisplaySize();
        if (mWindow != null && (mWindowAttributes.fullscreen || mWindowAttributes.desktop)) { mWindowSizeDirty = false; return; }
        int[] size = computeWindowSize(
                mView, mWindowAttributes, display[0], display[1]);
        if (mWindow != null && (size[0] != mWidth || size[1] != mHeight))
            mWindow.resize(size[0], size[1]);
        mWidth = size[0]; mHeight = size[1];
        mWindowSizeDirty = false;
    }
    /** Resolve client size in pixels within the supplied display area. No X11 dependency. */
    public int[] computeWindowSize(View view, WindowManager.LayoutParams params,
                                   int availableWidth, int availableHeight) {
        if (availableWidth <= 0 || availableHeight <= 0)
            throw new IllegalArgumentException("Display area must be positive");
        int widthSpec = makeWindowMeasureSpec(params.desktop ? -1 : params.width, availableWidth);
        int heightSpec = makeWindowMeasureSpec(params.desktop ? -1 : params.height, availableHeight);
        view.measure(widthSpec, heightSpec);
        // X11 windows require at least one pixel, even for empty WRAP_CONTENT views.
        return new int[] { Math.max(1, Math.min(availableWidth, view.getMeasuredWidth())),
                Math.max(1, Math.min(availableHeight, view.getMeasuredHeight())) };
    }

    private static int makeWindowMeasureSpec(int requested, int available) {
        if (requested < ViewGroup.LayoutParams.WRAP_CONTENT)
            throw new IllegalArgumentException("Invalid window dimension: " + requested);
        return View.MeasureSpec.makeMeasureSpec(
                requested >= 0 ? Math.min(requested, available) : available,
                requested == ViewGroup.LayoutParams.WRAP_CONTENT
                        ? View.MeasureSpec.AT_MOST : View.MeasureSpec.EXACTLY);
    }

    @Override public void requestLayout() { mWindowSizeDirty = true; scheduleTraversals(); }
    @Override public void invalidate() { scheduleTraversals(); }
    void scheduleTraversals() {
        if (mClosed || mMinimized || mTraversalScheduled) return;
        mTraversalScheduled = true;
        mFrameRequestNanos = System.nanoTime();
        mChoreographer.postCallback(Choreographer.CALLBACK_TRAVERSAL, () -> {
            mTraversalScheduled = false;
            if (!mClosed && !mMinimized) performTraversals();
        }, this);
    }
    private void cancelTraversal() {
        mChoreographer.removeCallbacks(Choreographer.CALLBACK_TRAVERSAL, null, this);
        mTraversalScheduled = false;
    }
    private void performTraversals() {
        long requestNanos = mFrameRequestNanos;
        long begin=mFrameTimings==null?0:System.nanoTime();
        if (mWindowSizeDirty) resolveWindowSize();
        if (mWindow == null) {
            mWindow = new XWindow(mWidth, mHeight, mWindowAttributes.getTitle(), mWindowAttributes.desktop, mWindowAttributes.systemUi);
            mSurface = new Surface(mWindow, mWidth, mHeight);
        }
        BufferedImage frame = mSurface.lockCanvas(mWidth, mHeight);
        renderIntoImage(mView, frame);
        long composed=mFrameTimings==null?0:System.nanoTime();
        // Surface owns the buffer and posts it to the X11 consumer.
        mSurface.unlockCanvasAndPost(frame);
        if(mFrameTimings!=null)mFrameTimings.record(mChoreographer.getCurrentFrame(),requestNanos,begin,composed,System.nanoTime());
    }
    /** Also used by headless regression tests; no X11 or native library required. */
    public static BufferedImage renderToImage(View view, int width, int height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Frame size must be positive");
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        renderIntoImage(view, image);
        return image;
    }
    private static void renderIntoImage(View view, BufferedImage image) {
        int width = image.getWidth(), height = image.getHeight();
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
        try (Canvas canvas = new Canvas(image)) {
            canvas.drawColor(0xffffffff);
            view.draw(canvas);
        }
    }
    @Override public void close() {
        if (mClosed) return;
        mClosed = true;
        cancelTraversal();
        if (mSurface != null) mSurface.close();
        Window.Callback callback = mWindowCallback;
        mWindowCallback = null;
        try {
            if (mWindow != null) mWindow.close();
        } finally {
            try {
                if (mView != null) {
                    try {
                        mView.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_CANCEL, 0, 0));
                    } finally {
                        mView.mParent = null;
                    }
                }
            } finally {
                if (callback != null) callback.onWindowClosed();
            }
        }
    }
}
