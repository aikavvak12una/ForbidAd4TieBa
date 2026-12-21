package android.util;

import java.util.ArrayList;
import java.util.List;

/** JVM logging fixture for HookInstaller failure reporting tests. */
public final class Log {
    public static final int INFO = 4;
    public static final int WARN = 5;
    public static final int ERROR = 6;
    public static final List<String> entries = new ArrayList<>();

    public static int println(int priority, String tag, String message) {
        entries.add(priority + "/" + tag + ": " + message);
        return 0;
    }

    public static int i(String tag, String message) {
        return println(INFO, tag, message);
    }

    public static int w(String tag, String message) {
        return println(WARN, tag, message);
    }

    public static int e(String tag, String message) {
        return println(ERROR, tag, message);
    }
}
