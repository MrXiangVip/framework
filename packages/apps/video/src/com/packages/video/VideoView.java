package com.packages.video;

import com.android.content.Context;
import com.android.graphics.Canvas;
import com.android.os.Handler;
import com.android.util.AttributeSet;
import com.android.view.*;
import com.android.widget.EditText;
import com.android.widget.Button;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Local video library, software picture surface and playback controls in the existing X11 window. */
public class VideoView extends ViewGroup {
    private final VideoEngine engine = new VideoEngine();
    private final TorrentManager torrents = new TorrentManager();
    private List<TorrentManager.Entry> torrentEntries = Collections.emptyList();
    private boolean torrentMode;
    private int workGeneration;
    private Future<?> activeWork;
    private final PlaybackHistory history = new PlaybackHistory();
    private boolean fullscreen, controlsVisible = true, resumePending, wakingControls;
    private long interaction = System.nanoTime(), lastPictureClick, lastCheckpoint;
    private java.util.function.Consumer<Boolean> fullscreenListener = value -> {};
    public void setFullscreenListener(java.util.function.Consumer<Boolean> listener) { fullscreenListener = listener; }
    public boolean isFullscreen() { return fullscreen; }
    public boolean areControlsVisible() { return controlsVisible; }
    public void toggleFullscreen() {
        if (!viewing) return;
        fullscreen = !fullscreen; showControls(); fullscreenListener.accept(fullscreen); requestLayout(); invalidate();
    }
    private void showControls() { interaction = System.nanoTime(); if (!controlsVisible) { controlsVisible = true; requestLayout(); } }
    private void checkpoint() {
        if (disposed || engine.getState().equals("Stopped") || engine.getMedia() == null) return;
        final VideoEngine.Media media = engine.getMedia(); final double position = engine.getPosition(); final int volume = engine.getVolume();
        io.execute(() -> { try { history.save(media, position, volume); } catch (Exception e) { com.android.util.Log.w("Cannot save video history: " + e.getMessage()); } });
    }
    private final Path home;
    private Path directory;
    private List<Path> files = new ArrayList<>();
    private final Map<String, Control> controls = new LinkedHashMap<>();
    private final FileRow[] rows = new FileRow[8];
    private final EditText input;
    private final Picture picture;
    private final Timeline timeline;
    private int page, capacity = 5, inset = 24;
    private boolean busy, viewing, disposed;
    private String status = "";
    private Timer timer;
    private final AtomicBoolean refreshPending = new AtomicBoolean();
    private final Handler ui = new Handler(message -> {
        ((Runnable) message.obj).run(); return true;
    });
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> { Thread worker = new Thread(r, "video-library"); worker.setDaemon(false); return worker; });

    private static final int INK = 0xffe8f0ff, MUTED = 0xff9cafca, ACCENT = 0xff83b6ff;

    public VideoView(Context context, AttributeSet attrs) {
        super(context, attrs); mBackground = 0xff101b2d;
        home = Paths.get(System.getProperty("framework.video.directory", Paths.get(System.getProperty("user.home"), "Videos").toString())).toAbsolutePath().normalize(); directory = home;
        control("open", "Open", this::openInput);
        control("torrent", "Torrent task", this::showTorrent);
        control("download_pause", "Pause download", () -> { torrents.togglePause(); invalidate(); });
        control("cancel", "Cancel task", this::cancelTorrent);
        control("home", "Videos", () -> browse(home)); control("up", "Up", () -> { if (directory.getParent() != null) browse(directory.getParent()); }); control("refresh", "Refresh", () -> browse(directory));
        control("previous", "< Previous", () -> { if (page > 0) { page--; invalidate(); } }); control("next", "Next >", () -> { if ((page + 1) * capacity < files.size()) { page++; invalidate(); } });
        control("fullscreen", "Full screen", this::toggleFullscreen);
        control("restart", "Restart", () -> { resumePending = false; status = ""; engine.open(engine.getMedia()); invalidate(); });
        control("play", "Play", () -> { resumePending = false; status = ""; engine.togglePause(); clearFocus(); invalidate(); });
        control("stop", "Stop", () -> { checkpoint(); engine.stop(); invalidate(); });
        control("rewind", "-10 sec", () -> seekBy(-10)); control("forward", "+10 sec", () -> seekBy(10));
        control("library", "Library", () -> { checkpoint(); if (fullscreen) toggleFullscreen(); engine.stop(); viewing = false; clearFocus(); browse(directory); });
        control("mute", "Mute", () -> { engine.setMuted(!engine.isMuted()); invalidate(); });
        control("volume_down", "Volume -", () -> { engine.setVolume(engine.getVolume() - 10); invalidate(); }); control("volume_up", "Volume +", () -> { engine.setVolume(engine.getVolume() + 10); invalidate(); });
        input = new EditText(context) { @Override protected void onDraw(Canvas canvas) { canvas.fillRect(0, 0, getWidth(), getHeight(), 0xff1c2b43); super.onDraw(canvas); } }; input.setId("path"); input.setSingleLine(); input.setMaxLength(4096); input.setTextSize(13); input.setTextColor(INK); addView(input, new LayoutParams(-2, -2));
        picture = new Picture(context); picture.setId("picture"); addView(picture, 0, new LayoutParams(-2, -2));
        timeline = new Timeline(context); timeline.setId("timeline"); addView(timeline, new LayoutParams(-2, -2));
        for (int i = 0; i < rows.length; i++) { rows[i] = new FileRow(context, i); rows[i].setId("row_" + i); addView(rows[i], new LayoutParams(-2, -2)); }
        String startup = System.getProperty("framework.video.file");
        if (startup != null) { setInput(input, startup); openInput(); } else browse(home);
    }
    private void control(String id, String text, Runnable action) {
        Control button = new Control(getContext(), text); button.setId(id); button.setOnClickListener(v -> { if (!busy || id.equals("cancel")) action.run(); });
        controls.put(id, button); addView(button, new LayoutParams(-2, -2));
    }
    private interface Work { Runnable run() throws Exception; }
    private void work(String description, Work task) {
        if (busy || disposed) return;
        final int generation = ++workGeneration;
        busy = true; status = description; invalidate();
        activeWork = io.submit(() -> {
            Runnable done;
            try { done = task.run(); }
            catch (Exception e) { String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); done = () -> status = "Error: " + error; }
            final Runnable action = done;
            ui.sendMessage(ui.obtainMessage(0, (Runnable) () -> { if (generation != workGeneration || disposed) return; busy = false; if (!disposed) { action.run(); requestLayout(); invalidate(); } }));
        });
    }
    private void openInput() {
        try {
            String value = input.getText().trim();
            if (value.regionMatches(true, 0, "magnet:", 0, 7)) {
                if (busy || disposed) return;
                checkpoint(); engine.stop(); if (fullscreen) toggleFullscreen();
                files = new ArrayList<>(); torrentEntries = Collections.emptyList(); page = 0; torrentMode = false; viewing = false;
                requestLayout();
                work("Fetching magnet metadata... Esc / Cancel task to cancel", () -> {
                    List<TorrentManager.Entry> loaded = torrents.loadMagnet(value);
                    return () -> showTorrentEntries(loaded);
                });
            } else open(directory.resolve(value));
        }
        catch (InvalidPathException e) { status = "Invalid file path"; invalidate(); }
    }
    private void open(Path path) {
        work("Opening...", () -> {
            Path absolute = path.toAbsolutePath().normalize();
            if (Files.isDirectory(absolute)) return scan(absolute);
            if (absolute.toString().toLowerCase(Locale.ROOT).endsWith(".torrent")) {
                List<TorrentManager.Entry> loaded = torrents.load(absolute);
                return () -> showTorrentEntries(loaded);
            }
            VideoEngine.Media media = VideoEngine.probe(absolute);
            double saved = 0; int volume = engine.getVolume();
            try { saved = history.position(media); volume = history.volume(); } catch (Exception e) { com.android.util.Log.w("Cannot read video history: " + e.getMessage()); }
            final double resume = saved; final int savedVolume = volume;
            return () -> { checkpoint(); engine.setVolume(savedVolume); resumePending = resume > 0; engine.open(media, resume, resumePending); showControls(); directory = media.file.getParent(); setInput(input, media.file.toString()); torrentMode = false; viewing = true; clearFocus(); status = resumePending ? "Resume from " + time(resume) + "? Choose Play or Restart." : ""; };
        });
    }
    private void browse(Path path) { work("Reading video library...", () -> scan(path)); }
    private Runnable scan(Path path) throws Exception {
        Path absolute = path.toAbsolutePath().normalize(); List<Path> entries = new ArrayList<>(); boolean limited = false;
        if (Files.exists(absolute)) {
            if (!Files.isDirectory(absolute)) throw new java.io.IOException("Choose a video directory");
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(absolute)) {
                for (Path entry : stream) {
                    if (entry.getFileName().toString().startsWith(".")) continue;
                    if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS) || (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS) && entry.getFileName().toString().toLowerCase(Locale.ROOT).matches(".*\\.(mp4|mkv|avi|mov|webm|m4v|mpg|mpeg|ts|3gp|ogv|wmv|flv|torrent)"))) {
                        if (entries.size() >= 2000) { limited = true; break; } entries.add(entry);
                    }
                }
            }
        }
        entries.sort(Comparator.comparing((Path entry) -> !Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)).thenComparing(entry -> entry.getFileName().toString().toLowerCase(Locale.ROOT)).thenComparing(Path::toString));
        final boolean truncated = limited;
        return () -> { checkpoint(); engine.stop(); directory = absolute; setInput(input, directory.toString()); files = entries; page = 0; viewing = false; torrentMode = false; clearFocus(); status = truncated ? "First 2000 entries only" : entries.size() + " videos / folders"; };
    }
    private void showTorrent() {
        work("Reading torrent task...", () -> { List<TorrentManager.Entry> loaded = torrents.restore(); return () -> showTorrentEntries(loaded); });
    }
    private void showTorrentEntries(List<TorrentManager.Entry> loaded) {
        checkpoint(); engine.stop(); if (fullscreen) toggleFullscreen();
        torrentEntries = loaded; files = new ArrayList<>(); for (TorrentManager.Entry entry : loaded) files.add(entry.path);
        torrentMode = true; viewing = false; page = 0; clearFocus();
        status = "Choose a video to download and play. Existing data is kept.";
    }
    private void playTorrent(TorrentManager.Entry entry) {
        checkpoint(); engine.stop();
        work("Buffering torrent... Esc / Cancel task to cancel", () -> {
            String url = torrents.start(entry);
            VideoEngine.Media media = VideoEngine.probeStream(entry.path, url, torrents::isBuffering);
            double resume = history.position(media);
            return () -> { engine.open(media, resume, resume > 0); resumePending = resume > 0; viewing = true; torrentMode = false; status = ""; clearFocus(); showControls(); };
        });
    }
    private void cancelTorrent() {
        ++workGeneration; if (activeWork != null) activeWork.cancel(true);
        busy = false; engine.stop(); torrents.stop(); status = "Task cancelled; downloaded files kept";
        invalidate(); requestLayout();
    }
    private void seekBy(double seconds) { engine.seek(engine.getPosition() + seconds); clearFocus(); invalidate(); }
    public VideoEngine getEngine() { return engine; }
    public boolean isBusy() { return busy; }
    public boolean isViewing() { return viewing; }
    public String getStatus() { return status; }
    public int getFileCount() { return files.size(); }
    public String getDirectory() { return directory.toString(); }
    public String getRowName(int row) { int index = page * capacity + row; return index < files.size() ? files.get(index).getFileName().toString() : ""; }
    public void closePlayer() {
        if (disposed) return;
        checkpoint(); disposed = true; ++workGeneration; if (activeWork != null) activeWork.cancel(true); torrents.close(); io.shutdown(); engine.close();
        ui.removeMessages(0);
        if (timer != null) { timer.cancel(); timer = null; }
    }
    private boolean attached() { View root = this; while (root.getParent() instanceof View) root = (View) root.getParent(); return root.getParent() != null; }
    private void refresh() {
        if (timer != null) return;
        timer = new Timer("video-refresh", true);
        timer.scheduleAtFixedRate(new TimerTask() {
            @Override public void run() {
                if (refreshPending.compareAndSet(false, true)) ui.sendMessage(ui.obtainMessage(0, (Runnable) () -> {
                    refreshPending.set(false); if (disposed) return;
                    if (!attached()) closePlayer(); else if (viewing) {
                        long now = System.nanoTime(); engine.updateRenderSize();
                        if (fullscreen && controlsVisible && !resumePending && engine.getState().equals("Playing")
                                && !timeline.dragging && now - interaction > TimeUnit.SECONDS.toNanos(3)) {
                            controlsVisible = false; requestLayout();
                        }
                        if (now - lastCheckpoint > TimeUnit.SECONDS.toNanos(5)) { lastCheckpoint = now; checkpoint(); }
                        invalidate();
                    } else if (torrentMode || busy) invalidate();
                }));
            }
        }, 40, 40);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (wakingControls) {
            if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) wakingControls = false;
            return true;
        }
        if (fullscreen && !controlsVisible && event.getAction() == MotionEvent.ACTION_DOWN) {
            wakingControls = true; showControls(); invalidate(); return true;
        }
        if (event.getAction() != MotionEvent.ACTION_HOVER || fullscreen) showControls();
        return super.dispatchTouchEvent(event);
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (busy) { if (event.getType() == KeyEvent.DOWN && event.getValue() == KeyEvent.ESCAPE) cancelTorrent(); return true; }
        showControls();
        if (viewing && event.getType() == KeyEvent.TEXT && (event.getValue() == 'f' || event.getValue() == 'F')) { toggleFullscreen(); return true; }
        if (fullscreen && event.getType() == KeyEvent.DOWN && event.getValue() == KeyEvent.ESCAPE) { toggleFullscreen(); return true; }
        if (event.getType() == KeyEvent.DOWN && (event.getValue() == KeyEvent.TAB || event.getValue() == KeyEvent.ISO_LEFT_TAB)) {
            if (input.getWidth() > 0) input.requestFocus();
            return true;
        }
        if (event.getType() == KeyEvent.DOWN && event.getValue() == KeyEvent.ESCAPE) {
            clearFocus(); if (viewing) { checkpoint(); engine.stop(); viewing = false; browse(directory); } invalidate(); return true;
        }
        if (input.isFocused()) {
            if (event.getType() == KeyEvent.DOWN && event.getValue() == KeyEvent.ENTER) { openInput(); return true; }
            if (input.dispatchKeyEvent(event)) { invalidate(); return true; } return false;
        }
        if (viewing) {
            if (event.getType() == KeyEvent.DOWN) {
                if (event.getValue() == KeyEvent.LEFT) { seekBy(-10); return true; }
                if (event.getValue() == KeyEvent.RIGHT) { seekBy(10); return true; }
                if (event.getValue() == KeyEvent.HOME) { engine.seek(0); return true; }
            } else if (event.getType() == KeyEvent.TEXT) {
                if (event.getValue() == ' ') { resumePending = false; status = ""; engine.togglePause(); invalidate(); return true; }
                if (event.getValue() == 'm' || event.getValue() == 'M') { engine.setMuted(!engine.isMuted()); invalidate(); return true; }
            }
        }
        return false;
    }
    private static void setInput(EditText field, String value) {
        field.setText(value);
        field.setSelection(field.getText().length());
    }
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize(600, widthSpec), resolveSize(800, heightSpec)); inset = Math.min(24, getMeasuredWidth() / 20);
        int previous = capacity; capacity = Math.max(1, Math.min(8, (getMeasuredHeight() - 282) / 76));
        if (previous != capacity) page = Math.min(page, Math.max(0, (files.size() - 1) / capacity));
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(40, MeasureSpec.EXACTLY));
    }
    private void place(View view, int x, int y, int width, int height) { view.layout(x, y, x + Math.max(0, width), y + Math.max(0, height)); }
    private void place(String id, int x, int y, int width, int height) { place(controls.get(id), x, y, width, height); }
    private int playerBottom() { return fullscreen ? Math.max(1, getHeight() - 190) : Math.max(120, getHeight() - 240); }
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < getChildCount(); i++) place(getChildAt(i), 0, 0, 0, 0);
        if (viewing && fullscreen && !controlsVisible) {
            place(picture, 0, 0, getWidth(), getHeight()); engine.setRenderSize(getWidth(), getHeight()); return;
        }
        place("cancel", getWidth() - inset - 110, 8, 110, 30);
        if (!viewing) place("torrent", Math.max(inset + 100, getWidth() - inset - 244), 8, 126, 30);
        int width = getWidth() - inset * 2, third = (width - 16) / 3;
        if (!viewing) { place(input, inset, 90, width - 68, 40); place("open", getWidth() - inset - 60, 90, 60, 40); }
        if (!viewing) {
            String[] tools = torrentMode ? new String[]{"home", "download_pause", "torrent"} : new String[]{"home", "up", "refresh"}; for (int i = 0; i < 3; i++) place(tools[i], inset + i * (third + 8), 142, third, 36);
            for (int i = 0; i < capacity; i++) place(rows[i], inset, 194 + i * 76, width, 68);
            place("previous", inset, getHeight() - 76, 100, 38); place("next", getWidth() - inset - 100, getHeight() - 76, 100, 38);
        } else {
            int bottom = playerBottom(); place(picture, fullscreen ? 0 : inset, fullscreen ? 0 : 90, fullscreen ? getWidth() : width, Math.max(1, bottom - (fullscreen ? 0 : 90)));
            engine.setRenderSize(picture.getWidth(), picture.getHeight());
            place("fullscreen", Math.max(inset, getWidth() - inset - 120), fullscreen ? 8 : 44, 120, 32);
            if (engine.getMedia() != null && engine.getMedia().input.startsWith("http:") && !fullscreen) place("torrent", getWidth() / 2 - 63, 8, 126, 30);
            if (resumePending) place("restart", getWidth() / 2 - 50, fullscreen ? 8 : 44, 100, 32); place(timeline, inset, bottom + 25, width, 22);
            String[] primary = {"rewind", "play", "forward"}, secondary = {"stop", "mute", "library"};
            for (int i = 0; i < 3; i++) { place(primary[i], inset + i * (third + 8), bottom + 60, third, 36); place(secondary[i], inset + i * (third + 8), bottom + 106, third, 36); }
            place("volume_down", inset, bottom + 152, 90, 32); place("volume_up", getWidth() - inset - 90, bottom + 152, 90, 32);
        }
    }
    @Override protected void onDraw(Canvas canvas) {
        if (!disposed && attached() && timer == null) refresh();
        if (fullscreen && !controlsVisible) return;
        if (!fullscreen) canvas.drawText("VIDEO", inset, 39, 25, INK); if (!fullscreen) canvas.drawText(viewing && engine.getMedia() != null ? fit(engine.getMedia().file.getFileName().toString(), Math.max(80, getWidth() / 2 - inset - 60), 13) : torrentMode ? "Torrent / select a video" : "Open a video, .torrent or magnet link", inset, 65, 13, MUTED);
        int width = getWidth() - inset * 2;
        if (viewing) {
            VideoEngine.Media media = engine.getMedia();
            canvas.drawText(time(engine.getPosition()), inset, playerBottom() + 17, 12, MUTED);
            canvas.drawText(time(media == null ? 0 : media.duration), getWidth() - inset - 62, playerBottom() + 17, 12, MUTED);
            canvas.drawText((engine.isMuted() ? "Muted / " : "") + engine.getVolume() + "%", getWidth() / 2 - 37, playerBottom() + 174, Math.min(13, getWidth() / 27), MUTED);
            if (fullscreen) return;
            String message = !engine.getError().isEmpty() ? "Error: " + engine.getError() : !status.isEmpty() ? status : engine.getState();
            canvas.drawText(fit(message, width, 12), inset, getHeight() - 35, 12, engine.getState().equals("Error") ? 0xffffb4a9 : ACCENT);
            canvas.drawText(fit(engine.getMedia() != null && engine.getMedia().input.startsWith("http:") ? torrents.status() : engine.getAudioStatus(), width, 11), inset, getHeight() - 15, 11, MUTED);
        } else {
            if (files.isEmpty()) { canvas.drawText(torrents.isFetchingMetadata() ? "Fetching magnet metadata..." : "No videos in this folder", inset, 235, Math.min(21, getWidth() / 16), INK); canvas.drawText(torrents.isFetchingMetadata() ? "Waiting for peers. Esc / Cancel task to cancel." : "Enter a file, folder or magnet link above.", inset, 267, Math.min(14, getWidth() / 27), MUTED); }
            canvas.drawText((page + 1) + " / " + Math.max(1, (files.size() + capacity - 1) / capacity), getWidth() / 2 - 18, getHeight() - 50, 14, MUTED);
            canvas.drawText(fit(torrents.isFetchingMetadata() || torrentMode && !busy && !status.startsWith("Error") ? torrents.status() : status, width, 12), inset, getHeight() - 16, 12, ACCENT);
        }
    }
    private static String time(double seconds) { long value = Math.max(0, (long) seconds); return String.format(Locale.ROOT, "%02d:%02d:%02d", value / 3600, value / 60 % 60, value % 60); }
    private static String fit(String text, int width, int size) {
         int end = text.length();
        while (end > 0 && com.android.graphics.FontManager.measureText(text.substring(0, end) + (end < text.length() ? "..." : ""), size) > width) end = text.offsetByCodePoints(end, -1);
        return text.substring(0, end) + (end < text.length() ? "..." : "");
    }
    private final class FileRow extends View {
        final int row;
        FileRow(Context context, int row) { super(context); this.row = row; setOnClickListener(v -> { int index = page * capacity + row; if (!busy && index < files.size()) { if (torrentMode) playTorrent(torrentEntries.get(index)); else open(files.get(index)); } }); }
        @Override protected void onDraw(Canvas canvas) {
            int index = page * capacity + row; if (index >= files.size()) return;
            Path file = files.get(index); boolean folder = Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS);
            canvas.fillRect(0, 0, getWidth(), getHeight(), isPressed() ? 0xff2d466a : 0xff1c2b42);
            canvas.drawText(fit(file.getFileName().toString(), getWidth() - 24, 16), 12, 26, 16, INK);
            canvas.drawText(torrentMode ? String.format(Locale.ROOT, "%.1f MiB / download and play", torrentEntries.get(index).size / 1048576.0) : folder ? "Folder >" : file.toString().endsWith(".torrent") ? "Torrent / click to import" : "Video / click to play", 12, 51, 12, ACCENT);
        }
    }
    private final class Picture extends View {
        Picture(Context context) { super(context); setOnClickListener(v -> {
            long now = System.nanoTime(); if (now - lastPictureClick < TimeUnit.MILLISECONDS.toNanos(350)) { lastPictureClick = 0; toggleFullscreen(); }
            else lastPictureClick = now;
        }); }
        @Override protected void onDraw(Canvas canvas) {
            canvas.fillRect(0, 0, getWidth(), getHeight(), 0xff050a12);
            java.awt.image.BufferedImage frame = engine.getFrame();
            if (frame == null) { canvas.drawText(engine.getState().equals("Opening") ? "Opening video..." : "Press Play", 12, Math.max(22, getHeight()/2), 17, MUTED); return; }
            double scale = Math.min((double) getWidth() / frame.getWidth(), (double) getHeight() / frame.getHeight()); int w = (int) (frame.getWidth() * scale), h = (int) (frame.getHeight() * scale);
            canvas.drawImage(frame, (getWidth() - w) / 2, (getHeight() - h) / 2, w, h);
        }
    }
    private final class Timeline extends View {
        boolean dragging; double fraction;
        Timeline(Context context) { super(context); }
        @Override protected boolean onTouchEvent(MotionEvent event) {
            VideoEngine.Media media = engine.getMedia(); if (media == null || media.duration <= 0) return false;
            if (event.getAction() == MotionEvent.ACTION_DOWN) dragging = true;
            if (!dragging) return false;
            fraction = Math.max(0, Math.min(1, (double) event.getX() / Math.max(1, getWidth())));
            if (event.getAction() == MotionEvent.ACTION_UP) { dragging = false; engine.seek(fraction * media.duration); clearFocus(); }
            if (event.getAction() == MotionEvent.ACTION_CANCEL) dragging = false;
            invalidate(); return true;
        }
        @Override protected void onDraw(Canvas canvas) {
            VideoEngine.Media media = engine.getMedia(); double value = dragging ? fraction : media == null || media.duration <= 0 ? 0 : Math.min(1, engine.getPosition() / media.duration);
            canvas.fillRect(0, 8, getWidth(), 5, 0xff334a6a); canvas.fillRect(0, 8, (int) (getWidth() * value), 5, ACCENT); canvas.fillRect(Math.min(getWidth() - 5, (int) (getWidth() * value)), 3, 5, 15, INK);
        }
    }
    private final class Control extends Button {
        final String label;
        Control(Context context, String label) { super(context); this.label = label; }
        @Override protected void onDraw(Canvas canvas) {
            canvas.fillRect(0, 0, getWidth(), getHeight(), isPressed() ? 0xff345581 : 0xff213653); canvas.strokeRect(0, 0, getWidth(), getHeight(), 0xff47658c);
            String text = getId().equals("download_pause") ? torrents.handle() == null ? "Choose a video" : torrents.isPaused() ? "Resume download" : "Pause download" : getId().equals("fullscreen") ? fullscreen ? "Exit full screen" : "Full screen" : getId().equals("play") ? engine.getState().equals("Playing") || engine.getState().equals("Opening") || engine.getState().equals("Buffering") ? "Pause" : "Play" : getId().equals("mute") && engine.isMuted() ? "Unmute" : label;
            text = fit(text, getWidth() - 8, 13); int width = (int) com.android.graphics.FontManager.measureText(text, 13); canvas.drawText(text, Math.max(4, (getWidth() - width)/2), getHeight()/2 + 5, 13, INK);
        }
    }

}
