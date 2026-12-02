package com.example.folderwallpaper;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import java.util.HashSet;
import java.util.Set;

/** All settings in one place. Read on every cycle so changes apply without restarting the wallpaper. */
public final class Prefs {

    private static final String FILE = "folder_wallpaper";
    static final String KEY_FOLDERS = "folders";
    static final String KEY_SUBFOLDERS = "subfolders";
    static final String KEY_INTERVAL = "interval_s";
    static final String KEY_SPEED = "speed_ms";
    static final String KEY_SHUFFLE = "shuffle";
    static final String KEY_CROP = "crop";
    static final String KEY_BG = "bg";
    static final String KEY_RANDOM = "random_transition";
    /** New key: the old list used different ids, so it is ignored once instead of switching the wrong effects off. */
    static final String KEY_DISABLED = "disabled_transitions_v5";
    static final String KEY_LOCK_PHOTO = "lock_photo";

    private final SharedPreferences sp;

    public Prefs(Context context) {
        sp = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public SharedPreferences raw() { return sp; }

    public Set<String> folders() { return new HashSet<>(sp.getStringSet(KEY_FOLDERS, new HashSet<>())); }

    public void setFolders(Set<String> uris) { sp.edit().putStringSet(KEY_FOLDERS, uris).apply(); }

    public boolean subfolders() { return sp.getBoolean(KEY_SUBFOLDERS, true); }

    public int intervalMs() { return Math.max(3, sp.getInt(KEY_INTERVAL, 10)) * 1000; }

    public int speedMs() { return Math.max(100, sp.getInt(KEY_SPEED, 1200)); }

    public boolean shuffle() { return sp.getBoolean(KEY_SHUFFLE, true); }

    /** true = crop to fill, false = fit inside the screen. */
    public boolean crop() { return sp.getBoolean(KEY_CROP, true); }

    public int background() { return sp.getInt(KEY_BG, Color.BLACK); }

    public boolean randomTransition() { return sp.getBoolean(KEY_RANDOM, true); }

    /** When on, the lock screen wallpaper changes to a folder photo each time the wallpaper becomes visible. */
    public boolean lockPhoto() { return sp.getBoolean(KEY_LOCK_PHOTO, true); }

    /** Ids of transitions the user has switched off. */
    public Set<String> disabledTransitions() {
        return new HashSet<>(sp.getStringSet(KEY_DISABLED, new HashSet<>()));
    }

    /** Transition ids that are currently allowed. */
    public int[] enabledTransitionIds() {
        Set<String> off = disabledTransitions();
        int[] tmp = new int[Transitions.ALL.size()];
        int n = 0;
        for (Transitions.Spec s : Transitions.ALL) {
            if (!off.contains(String.valueOf(s.id))) tmp[n++] = s.id;
        }
        if (n == 0) { // never leave the wallpaper with nothing to play
            return new int[]{0};
        }
        int[] out = new int[n];
        System.arraycopy(tmp, 0, out, 0, n);
        return out;
    }
}
