package com.packages.launcher;

import com.android.pm.LauncherActivityInfo;
import java.util.*;

/** Component IDs, not labels or pixels, define the persistent desktop layout. UI-thread owned. */
final class DesktopLayout {
    static final int PAGE_SIZE = 9, DEFAULT_DOCK_SIZE = 6;
    private final List<String> order, dock;
    private boolean initialized;

    DesktopLayout() { this(Collections.emptyList(), Collections.emptyList(), false); }
    DesktopLayout(List<String> order, List<String> dock, boolean initialized) {
        this.order = new ArrayList<>(order); this.dock = new ArrayList<>(dock); this.initialized = initialized;
    }
    DesktopLayout snapshot() { return new DesktopLayout(order, dock, initialized); }
    List<String> order() { return Collections.unmodifiableList(order); }
    List<String> dock() { return Collections.unmodifiableList(dock); }

    /** Keep surviving positions, compact removed entries, append newly discovered components. */
    void reconcile(List<LauncherActivityInfo> apps) {
        Set<String> available = new LinkedHashSet<>();
        for (LauncherActivityInfo app : apps) available.add(app.activityName);
        retainUnique(order, available); retainUnique(dock, available);
        for (String id : available) if (!order.contains(id)) order.add(id);
        if (!initialized) {
            for (String category : new String[]{"browser", "filebrowser", "video", "calendar", "clock", "camera"}) {
                for (LauncherActivityInfo app : apps) {
                    if (app.packageName.toLowerCase(Locale.ROOT).contains(category) && !dock.contains(app.activityName)) {
                        dock.add(app.activityName); break;
                    }
                }
            }
            for (String id : order) { if (dock.size() >= DEFAULT_DOCK_SIZE) break; if (!dock.contains(id)) dock.add(id); }
            initialized = true;
        }
    }
    private static void retainUnique(List<String> values, Set<String> available) {
        Set<String> seen = new HashSet<>();
        values.removeIf(id -> !available.contains(id) || !seen.add(id));
    }
    /** Insertion ordering: shift neighbors rather than swap or create hidden empty pages. */
    boolean drop(String id, boolean fromDock, boolean intoDock, int index) {
        return drop(id, fromDock, intoDock, index, Integer.MAX_VALUE);
    }
    boolean drop(String id, boolean fromDock, boolean intoDock, int index, int capacity) {
        if (!order.contains(id)) return false;
        if (intoDock) {
            if (!dock.contains(id) && dock.size() >= capacity)
                throw new IllegalStateException("Dock 已铺满屏幕，请先将一个快捷图标拖回应用区");
            List<String> before = new ArrayList<>(dock);
            dock.remove(id); dock.add(Math.max(0, Math.min(index, dock.size())), id);
            return !before.equals(dock);
        }
        List<String> before = new ArrayList<>(order);
        order.remove(id); order.add(Math.max(0, Math.min(index, order.size())), id);
        boolean unpinned = fromDock && dock.remove(id);
        return unpinned || !before.equals(order);
    }
}
