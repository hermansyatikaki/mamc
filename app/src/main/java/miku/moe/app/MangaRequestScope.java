package miku.moe.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;

public final class MangaRequestScope {
    private static final ThreadLocal<MangaRequestScope> CURRENT = new ThreadLocal<>();
    private final Set<Call> calls = Collections.newSetFromMap(new WeakHashMap<>());
    private final ArrayList<Runnable> cancelActions = new ArrayList<>();
    private volatile boolean cancelled;
    private final boolean screenWork;

    public MangaRequestScope() { this(false); }
    private MangaRequestScope(boolean screenWork) { this.screenWork = screenWork; }
    public static MangaRequestScope screen() { return new MangaRequestScope(true); }
    public boolean isScreenWork() { return screenWork; }

    public static MangaRequestScope current() { return CURRENT.get(); }
    public boolean isCancelled() { return cancelled; }

    public void run(Runnable action) {
        if (cancelled) return;
        MangaRequestScope previous = CURRENT.get();
        CURRENT.set(this);
        try { if (!cancelled) action.run(); }
        finally { if (previous == null) CURRENT.remove(); else CURRENT.set(previous); }
    }

    @FunctionalInterface
    public interface ResponseAction { void run() throws java.io.IOException; }

    public boolean runResponse(ResponseAction action) throws java.io.IOException {
        if (cancelled) return false;
        MangaRequestScope previous = CURRENT.get();
        CURRENT.set(this);
        try {
            if (cancelled) return false;
            action.run();
            return true;
        } finally { if (previous == null) CURRENT.remove(); else CURRENT.set(previous); }
    }

    public static void runDetached(Runnable action) {
        MangaRequestScope previous = CURRENT.get();
        CURRENT.remove();
        try { action.run(); }
        finally { if (previous != null) CURRENT.set(previous); }
    }

    public static void runWith(MangaRequestScope scope, Runnable action) {
        if (scope == null) action.run(); else scope.run(action);
    }

    public static boolean post(android.os.Handler handler, Runnable action) {
        MangaRequestScope scope = current();
        if (scope == null) return handler.post(action);
        if (scope.isCancelled()) return false;
        return handler.post(() -> scope.run(action));
    }

    public static Call newCall(OkHttpClient client, Request request) {
        return newCall(client, request, current());
    }

    static Call newCall(OkHttpClient client, Request request, MangaRequestScope scope) {
        OkHttpClient selected = client;
        Call call = selected.newCall(request);
        if (scope != null) scope.track(call);
        return call;
    }

    public synchronized void track(Call call) {
        if (cancelled) call.cancel(); else calls.add(call);
    }

    public void onCancel(Runnable action) {
        synchronized (this) {
            if (!cancelled) { cancelActions.add(action); return; }
        }
        action.run();
    }

    public void cancel() {
        ArrayList<Call> active;
        ArrayList<Runnable> actions;
        synchronized (this) {
            if (cancelled) return;
            cancelled = true;
            active = new ArrayList<>(calls);
            actions = new ArrayList<>(cancelActions);
            calls.clear();
            cancelActions.clear();
        }
        for (Call call : active) call.cancel();
        for (Runnable action : actions) action.run();
    }
}
