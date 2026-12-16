package com.packages.settings;

import com.android.content.Context;
import com.android.graphics.Canvas;
import com.android.os.Handler;
import com.android.view.*;
import com.android.widget.*;
import com.android.wallpaper.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** In-window image picker and wallpaper preview; no host GUI toolkit or external file dialog. */
final class WallpaperView extends ViewGroup {
    private final WallpaperStore store = WallpaperStore.userStore();
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "settings-wallpaper"); thread.setDaemon(true); return thread;
    });
    private boolean closed, busy, browsing;
    private final Handler ui = new Handler(message -> { if (!closed) ((Runnable) message.obj).run(); return true; });
    private WallpaperStore.Selection draft = WallpaperStore.builtin("mountain");
    private Path draftFile, directory;
    private BufferedImage preview;
    private final BufferedImage[] thumbnails = new BufferedImage[7];
    private final String[] ids = {"mountain", "dusk", "ocean", "ripples", "stars", "fireflies", "particles"}, names = {"山野", "暮色", "海蓝", "水波纹 · 动态", "星空 · 动态", "萤火虫 · 动态", "粒子 · 动态"};
    private final Button[] presets = new Button[7], rows = new Button[8];
    private final Button choose, apply, open, back, previous, next;
    private final EditText path;
    private List<Path> entries = Collections.emptyList();
    private int page, capacity = 8;
    private boolean previewActive, previewRendering;
    private BufferedImage previewSpare;
    private long previewEpoch = System.nanoTime(), previewPausedAt = previewEpoch;
    private AnimatedWallpaper previewScene; // worker only
    private String previewSceneId; // worker only
    private final Handler animation = new Handler(message -> { previewTick(); return true; });
    private String status = "正在加载壁纸…", name = "山野";

    WallpaperView(Context context) {
        super(context); setId("wallpaper_panel");
        for (int i = 0; i < presets.length; i++) {
            final int index = i;
            presets[i] = new Button(context) {
                @Override protected void onDraw(Canvas canvas) {
                    if (thumbnails[index] != null) drawCrop(canvas, thumbnails[index], 0, 0, getWidth(), getHeight() - 24);
                    canvas.fillRect(0, getHeight() - 24, getWidth(), 24, 0xffeef3f0);
                    canvas.drawText(names[index], 7, getHeight() - 6, index < 3 ? 14 : 12, 0xff193e3c);
                    if (draftFile == null && !draft.isImage() && draft.builtin.equals(ids[index]))
                        canvas.strokeRect(0, 0, getWidth(), getHeight(), 0xff2c60b9);
                }
            };
            presets[i].setId("wallpaper_" + ids[i]); presets[i].setOnClickListener(v -> selectPreset(index)); addView(presets[i], new LayoutParams(-2, -2));
        }
        choose = button("wallpaper_choose", "选择本地图片", () -> scan(directory == null ? Paths.get(System.getProperty("user.home")) : directory));
        apply = button("wallpaper_apply", "应用壁纸", this::apply);
        open = button("wallpaper_open", "打开路径", this::openPath);
        back = button("wallpaper_back", "取消选择", () -> { browsing = false; clearFocus(); status = "未更改壁纸，预览仍保留"; requestLayout(); invalidate(); schedulePreview(); });
        previous = button("wallpaper_previous", "上一页", () -> { if (page > 0) { page--; updateRows(); } });
        next = button("wallpaper_next", "下一页", () -> { if ((page + 1) * capacity < entries.size()) { page++; updateRows(); } });
        path = new EditText(context); path.setId("wallpaper_path"); path.setSingleLine(); path.setMaxCodePoints(4096); path.setTextSize(14);
        addView(path, new LayoutParams(-2, -2));
        for (int i = 0; i < rows.length; i++) {
            final int row = i;
            rows[i] = button("wallpaper_file_" + i, "", () -> {
                int index = page * capacity + row;
                if (index < entries.size()) open(entries.get(index));
            });
        }
        work(() -> {
            BufferedImage[] thumbs = new BufferedImage[7];
            for (int i = 0; i < thumbs.length; i++) thumbs[i] = WallpaperRenderer.builtin(ids[i], 240, 150);
            WallpaperStore.Selection saved;
            BufferedImage image;
            String message = "选择壁纸后点击应用；图片将等比缩放并居中裁剪";
            try { saved = store.load(); image = store.render(saved, 640, 400); }
            catch (Exception error) { saved = WallpaperStore.builtin("mountain"); image = store.render(saved, 640, 400); message = "当前壁纸不可用，预览默认山野；点击应用可恢复"; }
            final WallpaperStore.Selection value = saved; final BufferedImage rendered = image; final String text = message;
            return () -> { System.arraycopy(thumbs, 0, thumbnails, 0, thumbs.length); draft = value; preview = rendered; name = label(value); status = text; };
        });
    }
    private Button button(String id, String title, Runnable action) {
        Button button = new Button(getContext()); button.setId(id); button.setText(title); button.setTextSize(14);
        button.setOnClickListener(v -> { if (!busy) action.run(); }); addView(button, new LayoutParams(-2, -2)); return button;
    }
    private interface Work { Runnable run() throws Exception; }
    private void work(Work work) {
        if (closed || busy) return;
        busy = true; invalidate();
        io.execute(() -> {
            Runnable result;
            try { result = work.run(); }
            catch (Exception error) { final String text = error.getMessage(); result = () -> status = "操作失败：" + text; }
            final Runnable done = result;
            ui.sendMessage(ui.obtainMessage(0, (Runnable) () -> { busy = false; done.run(); requestLayout(); invalidate(); schedulePreview(); }));
        });
    }
    private static String label(WallpaperStore.Selection value) {
        if (value.isImage()) return "本地图片";
        switch (value.builtin) {
            case "dusk": return "暮色"; case "ocean": return "海蓝";
            case "ripples": return "水波纹"; case "stars": return "星空";
            case "fireflies": return "萤火虫"; case "particles": return "粒子";
            default: return "山野";
        }
    }
    private void selectPreset(int index) {
        if (busy) return;
        work(() -> {
            WallpaperStore.Selection value = WallpaperStore.builtin(ids[index]); BufferedImage image = store.render(value, 640, 400);
            return () -> { draft = value; draftFile = null; preview = image; name = names[index]; status = "预览：" + name + "，点击应用后更换桌面壁纸"; };
        });
    }
    private void apply() {
        final Path source = draftFile; final WallpaperStore.Selection value = draft;
        work(() -> {
            WallpaperStore.Selection saved;
            if (source != null) saved = store.importImage(source);
            else { store.save(value); saved = value; }
            return () -> { draft = saved; draftFile = null; status = "壁纸已应用，桌面将自动更新"; };
        });
    }
    private void openPath() {
        try { open(Paths.get(path.getText().trim()).toAbsolutePath().normalize()); }
        catch (InvalidPathException error) { status = "路径无效"; invalidate(); }
    }
    private void open(Path selected) {
        if (Files.isDirectory(selected)) { scan(selected); return; }
        work(() -> {
            BufferedImage image = WallpaperStore.crop(WallpaperStore.readImage(selected), 640, 400);
            return () -> { draftFile = selected; preview = image; name = selected.getFileName().toString(); browsing = false; clearFocus(); status = "图片已预览，点击应用后导入并设为壁纸"; };
        });
    }
    private void scan(Path selected) {
        work(() -> {
            Path folder = selected.toAbsolutePath().normalize();
            List<Path> found = new ArrayList<>();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
                for (Path child : stream) {
                    String name = child.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (name.startsWith(".")) continue;
                    if (Files.isDirectory(child) || name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")) found.add(child);
                    if (found.size() >= 2000) break;
                }
            }
            found.sort(Comparator.comparing((Path entry) -> !Files.isDirectory(entry)).thenComparing(entry -> entry.getFileName().toString().toLowerCase(Locale.ROOT)));
            if (folder.getParent() != null) found.add(0, folder.getParent());
            return () -> { directory = folder; entries = found; page = 0; browsing = true; path.setText(folder.toString()); clearFocus(); updateRows(); status = found.size() >= 2000 ? "目录较大，仅显示前 2000 项；可输入完整图片路径" : "选择 PNG / JPEG 图片，或输入完整路径"; };
        });
    }
    private void updateRows() {
        for (int i = 0; i < rows.length; i++) {
            int index = page * capacity + i;
            Path entry = index < entries.size() ? entries.get(index) : null;
            // File types were read while scanning, not while painting.
            rows[i].setText(entry == null ? "" : entry.equals(directory.getParent()) ? ".. / 上级目录" : entry.getFileName().toString());
        }
        requestLayout(); invalidate();
    }
    void setPreviewActive(boolean value) {
        if (closed || previewActive == value) return;
        previewActive = value;
        if (value) { previewEpoch += System.nanoTime()-previewPausedAt; schedulePreview(); }
        else { previewPausedAt = System.nanoTime(); animation.removeMessages(0); }
    }
    private void schedulePreview() {
        animation.removeMessages(0);
        if (!closed && previewActive && !browsing && draftFile == null && AnimatedWallpaper.supports(draft.builtin))
            animation.sendMessageDelayed(animation.obtainMessage(0,null),50);
    }
    private void previewTick() {
        if (closed || !previewActive) return;
        if (busy || previewRendering) { schedulePreview(); return; }
        if (browsing || draftFile != null || !AnimatedWallpaper.supports(draft.builtin)) return;
        previewRendering = true;
        final WallpaperStore.Selection value = draft;
        final BufferedImage reusable = previewSpare; previewSpare = null;
        final double seconds = (System.nanoTime()-previewEpoch)/1e9;
        io.execute(() -> {
            BufferedImage image = reusable != null && reusable.getWidth()==640 && reusable.getHeight()==400
                    ? reusable : new BufferedImage(640,400,BufferedImage.TYPE_INT_RGB);
            String failure = null;
            try {
                if (previewScene == null || !value.builtin.equals(previewSceneId)) {
                    previewScene = new AnimatedWallpaper(value.builtin,640,400); previewSceneId = value.builtin;
                }
                previewScene.render(image,seconds);
            } catch (Exception error) { failure = error.getMessage(); }
            final String error = failure;
            ui.sendMessage(ui.obtainMessage(1,(Runnable) () -> {
                previewRendering = false;
                if (error != null) { status = "动态预览失败：" + error; return; }
                if (previewActive && !browsing && draftFile == null && draft == value) {
                    previewSpare = preview; preview = image; invalidate();
                } else previewSpare = image;
                schedulePreview();
            }));
        });
    }
    boolean isBusy() { return busy; }
    String status() { return status; }
    void close() { closed = true; animation.removeMessages(0); ui.removeMessages(0); ui.removeMessages(1); io.shutdownNow(); preview = previewSpare = null; }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (busy && event.getAction() != MotionEvent.ACTION_CANCEL) return true;
        return super.dispatchTouchEvent(event);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (busy) return true;
        if (event.getType() == KeyEvent.DOWN && event.getValue() == KeyEvent.ESCAPE) {
            browsing = false; clearFocus(); requestLayout(); invalidate(); schedulePreview(); return true;
        }
        if (browsing) {
            if (event.getType() == KeyEvent.DOWN && (event.getValue() == KeyEvent.TAB || event.getValue() == KeyEvent.ISO_LEFT_TAB)) return path.requestFocus();
            if (path.isFocused()) {
                if (event.getType() == KeyEvent.DOWN && event.getValue() == KeyEvent.ENTER) { openPath(); return true; }
                return path.dispatchKeyEvent(event);
            }
        }
        return false;
    }
    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h));
        int old = capacity; capacity = Math.max(1, Math.min(rows.length, (getMeasuredHeight() - 202) / 44));
        if (old != capacity) { page = Math.min(page, Math.max(0, (entries.size() - 1) / capacity)); if (directory != null) updateRows(); }
        int available = Math.max(1, getMeasuredWidth() - 48);
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(40, MeasureSpec.EXACTLY));
    }
    private void place(View view, int x, int y, int w, int h) { view.layout(x, y, x + Math.max(0, w), y + Math.max(0, h)); }
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < getChildCount(); i++) place(getChildAt(i), 0, 0, 0, 0);
        int width = getWidth() - 48, half = (width - 12) / 2;
        if (browsing) {
            place(path, 24, 44, width - 112, 36); place(open, getWidth() - 124, 44, 100, 36);
            for (int i = 0; i < capacity && page * capacity + i < entries.size(); i++) place(rows[i], 24, 98 + i * 44, width, 38);
            place(previous, 24, getHeight() - 102, half, 34); place(next, 36 + half, getHeight() - 102, half, 34);
            place(back, 24, getHeight() - 60, width, 34);
        } else {
            int thumbHeight = presetHeight(), thumbY = getHeight() - 110 - thumbHeight*2 - 8;
            int third = (width - 16) / 3, fourth = (width - 24) / 4;
            for (int i = 0; i < 3; i++) place(presets[i], 24 + i * (third + 8), thumbY, third, thumbHeight);
            for (int i = 3; i < 7; i++) place(presets[i], 24 + (i-3)*(fourth+8), thumbY+thumbHeight+8, fourth, thumbHeight);
            place(choose, 24, getHeight() - 94, half, 40); place(apply, 36 + half, getHeight() - 94, half, 40);
        }
    }
    @Override protected void onDraw(Canvas canvas) {
        canvas.fillRect(0, 0, getWidth(), getHeight(), 0xfff3f6fc);
        canvas.drawText(browsing ? "选择本地图片" : "桌面壁纸 · " + shortText(name, getWidth() - 190, 18), 24, 24, 18, 0xff193e3c);
        if (!browsing && preview != null) {
            int height = Math.max(1, Math.min((getWidth() - 48) * 5 / 8, getHeight() - 172 - presetHeight()*2));
            int width = height * 8 / 5, x = (getWidth() - width) / 2;
            canvas.drawImage(preview, x, 38, width, height);
            canvas.strokeRect(x, 38, width, height, 0xffcbd5e5);
        }
        canvas.drawText(shortText(busy ? "正在处理，请稍候…" : status, getWidth() - 48), 24, getHeight() - 8, 12, 0xff2c60b9);
    }
    private int presetHeight() { return Math.min(90,Math.max(48,getHeight()/8)); }
    private static void drawCrop(Canvas canvas, BufferedImage image, int x, int y, int width, int height) {
        double scale = Math.max((double) width / image.getWidth(), (double) height / image.getHeight());
        int w = (int) Math.ceil(image.getWidth() * scale), h = (int) Math.ceil(image.getHeight() * scale);
        canvas.save(); canvas.clipRect(x, y, width, height);
        canvas.drawImage(image, x + (width - w) / 2, y + (height - h) / 2, w, h); canvas.restore();
    }
    private static String shortText(String value, int width) { return shortText(value, width, 12); }
    private static String shortText(String value, int width, int size) {
        while (!value.isEmpty() && com.android.graphics.FontManager.measureText(value, size) > Math.max(0, width))
            value = value.substring(0, value.offsetByCodePoints(value.length(), -1));
        return value;
    }
}
