package com.android.widget;

import com.android.app.Activity;
import com.android.os.Looper;
import com.android.policy.DecorView;
import java.lang.ref.WeakReference;
import java.util.Objects;

/** A non-interactive, Activity-local prompt. Call on the main UI thread. */
public final class Toast {
    public static final int LENGTH_SHORT = 0;
    public static final int LENGTH_LONG = 1;
    private final WeakReference<Activity> activity;
    private final String text;
    private final int duration;

    private Toast(Activity activity, CharSequence text, int duration) {
        this.activity = new WeakReference<>(Objects.requireNonNull(activity, "activity"));
        this.text = Objects.requireNonNull(text, "text").toString();
        if (duration != LENGTH_SHORT && duration != LENGTH_LONG)
            throw new IllegalArgumentException("Unknown Toast duration: " + duration);
        this.duration = duration;
    }

    public static Toast makeText(Activity activity, CharSequence text, int duration) {
        return new Toast(activity, text, duration);
    }

    public static Toast makeText(Activity activity, int stringId, int duration) {
        return makeText(activity, activity.getString(stringId), duration);
    }

    public void show() {
        checkUiThread();
        Activity host = activity.get();
        if (host == null || host.isDestroyed()) return;
        if (host.getWindow() == null) throw new IllegalStateException("Activity is not attached");
        ((DecorView) host.getWindow().getDecorView()).showToast(
                this, text, duration == LENGTH_LONG ? 3500 : 2000);
    }

    public void cancel() {
        checkUiThread();
        Activity host = activity.get();
        if (host != null && !host.isDestroyed() && host.getWindow() != null)
            ((DecorView) host.getWindow().getDecorView()).hideToast(this);
    }

    private static void checkUiThread() {
        if (Looper.myLooper() == null || Looper.myLooper() != Looper.getMainLooper())
            throw new IllegalStateException("Toast requires the main UI thread");
    }
}
