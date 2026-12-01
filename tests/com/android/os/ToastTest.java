package com.android.os;

import com.android.app.Activity;
import com.android.graphics.Canvas;
import com.android.view.View;
import com.android.widget.Toast;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Real message-queue timing and software-renderer integration, without X11. */
public final class ToastTest {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    private static BufferedImage render(Activity activity) {
        View decor = activity.getWindow().getDecorView();
        decor.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, 360, 240);
        BufferedImage image = new BufferedImage(360, 240, BufferedImage.TYPE_INT_ARGB);
        try (Canvas canvas = new Canvas(image)) { decor.draw(canvas); }
        return image;
    }

    private static Activity activity() {
        Activity activity = new Activity();
        activity.attach(null, null, null, null);
        return activity;
    }

    public static void main(String[] args) throws Exception {
        Looper.prepareMainLooper();
        MessageQueue queue = Looper.myLooper().mQueue;
        Activity activity = activity();
        int blank = render(activity).getRGB(180, 150);
        Toast first = Toast.makeText(activity, "保存成功", Toast.LENGTH_SHORT);
        long start = MessageQueue.nowMillis();
        first.show();
        check(render(activity).getRGB(180, 150) != blank);
        Message timeout = queue.next();
        check(timeout.when >= start + 2000);
        timeout.target.dispatchMessage(timeout);
        check(render(activity).getRGB(180, 150) == blank && queue.isEmpty());

        first.show();
        Toast second = Toast.makeText(activity, "新的提示", Toast.LENGTH_LONG);
        second.show();
        first.cancel();
        check(!queue.isEmpty() && render(activity).getRGB(180, 150) != blank);
        second.cancel();
        check(queue.isEmpty() && render(activity).getRGB(180, 150) == blank);

        Toast longText = Toast.makeText(activity,
                "这是一段较长的中文提示，用于验证自动换行和窗口内绘制。\n第二行包含 Emoji 😀，继续显示更多内容直到省略。",
                Toast.LENGTH_LONG);
        longText.show();
        File screenshot = new File(args.length == 0 ? "/tmp/framework-toast.png" : args[0]);
        ImageIO.write(render(activity), "png", screenshot);
        Activity other = activity();
        Toast.makeText(other, "另一个窗口", Toast.LENGTH_SHORT).show();
        activity.performDestroy();
        check(render(activity).getRGB(180, 150) == blank && !queue.isEmpty());
        other.performDestroy();
        check(queue.isEmpty());
        first.show();
        check(queue.isEmpty());

        final boolean[] rejected = {false};
        Thread worker = new Thread(() -> {
            try { first.show(); }
            catch (IllegalStateException expected) { rejected[0] = true; }
        });
        worker.start();
        worker.join();
        check(rejected[0]);
        System.out.println("ToastTest passed; screenshot: " + screenshot);
    }
}
