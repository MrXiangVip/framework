package com.android.app;

import com.android.content.Context;
import com.android.policy.PhoneWindow;
import com.android.res.Configuration;
import com.android.view.*;
import com.android.util.Log;
import com.android.am.ActivityManagerClient;
import java.io.File;

public class Activity extends ContextThemeWrapper implements Window.Callback {
    private static Activity activity;

    private boolean mResumed, mResumeRequested, mWindowMinimized, mDestroyed;
    private final Thread mUiThread = Thread.currentThread();
    private FragmentManager mFragments;

    public final FragmentManager getFragmentManager() {
        if (Thread.currentThread() != mUiThread) throw new IllegalStateException("FragmentManager requires the Activity UI thread");
        if (mFragments == null) {
            mFragments = new FragmentManager(this);
            if (mResumed && !mDestroyed) mFragments.dispatchResume();
        }
        return mFragments;
    }

    private Window mWindow;
    private WindowManager mWindowManager;
    View mDecor = null;
    /*package*/ ActivityThread mMainThread;

    private String TAG = "Activity.";

/*    Activity() {
        mWindow = new PhoneWindow(this);
    }*/

//    public static void main(String[] argv) {

//        setContentView( );
//        activity = new Activity();
//        activity.setContentView(1);
//    }



    public View findViewById(String id) { return getWindow().getDecorView().findViewById(id); }
    public View findViewById(int id) { return getWindow().getDecorView().findViewById(id); }

    public Window getWindow() {
        return mWindow;
    }
    public WindowManager getWindowManager() {
        return mWindowManager;
    }

    @Override public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) {
        if (mDecor != null && mDecor.getParent() != null) {
            mWindowManager.updateViewLayout(mDecor, attrs);
        }
    }

    public void attach(Context context, ActivityThread aThread, Configuration config, Window window) {
        attachBaseContext(context);
        mMainThread = aThread;

        mWindow = new PhoneWindow(this, window);
        mWindow.setCallback(this);
        mWindow.setWindowManager( new WindowManagerImpl(context),  null, false);
        mWindowManager = mWindow.getWindowManager();


    }

    public final void performCreate() {
        onCreate();
    }

    protected void onCreate() {
        Log.d(TAG, "onCreate");
    }

    /** Framework entry points; window events run on the Activity UI thread. */
    public final void performResume() {
        if (mDestroyed) return;
        mResumeRequested = true;
        if (mResumed || mWindowMinimized) return;
        mResumed = true;
        onResume();
        if (mFragments != null && mResumed && !mDestroyed) mFragments.dispatchResume();
    }

    public final void performPause() {
        if (!mResumed) return;
        mResumed = false;
        try { if (mFragments != null) mFragments.dispatchPause(); }
        finally { onPause(); }
    }

    @Override public final void onWindowMinimizedChanged(boolean minimized) {
        if (mDestroyed || mWindowMinimized == minimized) return;
        mWindowMinimized = minimized;
        if (minimized) performPause();
        else if (mResumeRequested) performResume();
    }

    @Override public final void onWindowClosed() {
        performDestroy();
    }

    public final boolean isDestroyed() { return mDestroyed; }

    /** Destroy once, including when callbacks re-enter window removal. */
    public final void performDestroy() {
        if (mDestroyed) return;
        mDestroyed = true;
        mResumeRequested = false;
        try {
            performPause();
        } finally {
            try {
                try { if (mFragments != null) mFragments.dispatchDestroy(); }
                finally { onDestroy(); }
            } finally {
                if (mWindow != null && mWindow.getDecorView() instanceof com.android.policy.DecorView)
                    ((com.android.policy.DecorView) mWindow.getDecorView()).clearToast();
                if (mWindow != null) mWindow.setCallback(null);
                mDecor = null;
                if (mMainThread != null) mMainThread.onActivityDestroyed(this);
                mMainThread = null;
            }
        }
    }

    protected void onDestroy() {
        Log.d(TAG, "onDestroy");
    }

    protected void onPause() {
        Log.d(TAG, "onPause");
    }

    protected void onResume() {
        Log.d(TAG, "onResume");
    }

    public void startActivity(String className){
        System.out.println("startActivity "+className);
        ActivityManagerClient.startActivity(className);
    }
	
    /** Resource path relative to the application APK, e.g. res/layout/activity_main.xml. */
    public void setContentView(int layoutId) {
        setContentView(getResources().getLayoutPath(layoutId));
    }

    public void setContentView(String layoutPath) {
        getWindow().setContentView(layoutPath);
    }

    public void setContentView(View view) {
        getWindow().setContentView(view);
    }

    public void setContentView( File filePath) {
        getWindow().setContentView(filePath);
    }
}
