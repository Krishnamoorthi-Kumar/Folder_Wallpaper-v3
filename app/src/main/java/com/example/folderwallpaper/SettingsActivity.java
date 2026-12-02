package com.example.folderwallpaper;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Built in code so the project has fewer XML files to keep in sync. */
public class SettingsActivity extends Activity {

    private static final int REQ_PICK_FOLDER = 1;

    private Prefs prefs;
    private LinearLayout folderList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 48, 48, 48);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        addTitle(root, getString(R.string.app_name));

        // Folders
        addLabel(root, getString(R.string.pick_folders));
        folderList = new LinearLayout(this);
        folderList.setOrientation(LinearLayout.VERTICAL);
        root.addView(folderList);
        refreshFolders();

        Button add = new Button(this);
        add.setText(R.string.add_folder);
        add.setOnClickListener(v -> pickFolder());
        root.addView(add);

        CheckBox sub = checkbox(root, R.string.include_subfolders, prefs.subfolders(),
                (b) -> prefs.raw().edit().putBoolean(Prefs.KEY_SUBFOLDERS, b).apply());

        // Timing
        EditText interval = numberField(root, R.string.interval, prefs.intervalMs() / 1000);
        interval.addTextChangedListener(new SimpleWatcher(s -> {
            int v = parse(s, 10);
            prefs.raw().edit().putInt(Prefs.KEY_INTERVAL, Math.max(3, v)).apply();
        }));

        EditText speed = numberField(root, R.string.transition_speed, prefs.speedMs());
        speed.addTextChangedListener(new SimpleWatcher(s -> {
            int v = parse(s, 1200);
            prefs.raw().edit().putInt(Prefs.KEY_SPEED, Math.max(100, v)).apply();
        }));

        // Order and scaling
        checkbox(root, R.string.shuffle, prefs.shuffle(),
                (b) -> prefs.raw().edit().putBoolean(Prefs.KEY_SHUFFLE, b).apply());
        checkbox(root, R.string.scale_crop, prefs.crop(),
                (b) -> prefs.raw().edit().putBoolean(Prefs.KEY_CROP, b).apply());
        checkbox(root, R.string.white_background, prefs.background() == Color.WHITE,
                (b) -> prefs.raw().edit().putInt(Prefs.KEY_BG, b ? Color.WHITE : Color.BLACK).apply());

        // Transitions
        checkbox(root, R.string.random_transitions, prefs.randomTransition(),
                (b) -> prefs.raw().edit().putBoolean(Prefs.KEY_RANDOM, b).apply());
        checkbox(root, R.string.lock_photo, prefs.lockPhoto(),
                (b) -> prefs.raw().edit().putBoolean(Prefs.KEY_LOCK_PHOTO, b).apply());
        Button choose = new Button(this);
        choose.setText(R.string.transitions_on);
        choose.setOnClickListener(v -> chooseTransitions());
        root.addView(choose);

        // Apply
        Button set = new Button(this);
        set.setText(R.string.set_wallpaper);
        set.setOnClickListener(v -> openWallpaperPicker());
        root.addView(set);

        Button update = new Button(this);
        update.setText("Check for update");
        update.setOnClickListener(v -> startActivity(new Intent(this, UpdateActivity.class)));
        root.addView(update);

        TextView note = new TextView(this);
        note.setText(R.string.lock_screen_note);
        note.setPadding(0, 32, 0, 0);
        root.addView(note);
    }

    private void addTitle(LinearLayout root, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(22);
        t.setPadding(0, 0, 0, 32);
        root.addView(t);
    }

    private void addLabel(LinearLayout root, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setPadding(0, 24, 0, 8);
        root.addView(t);
    }

    private CheckBox checkbox(LinearLayout root, int textRes, boolean checked, Setter setter) {
        CheckBox cb = new CheckBox(this);
        cb.setText(textRes);
        cb.setChecked(checked);
        cb.setOnCheckedChangeListener((v, c) -> setter.set(c));
        root.addView(cb);
        return cb;
    }

    private EditText numberField(LinearLayout root, int labelRes, int value) {
        TextView label = new TextView(this);
        label.setText(labelRes);
        label.setPadding(0, 24, 0, 0);
        root.addView(label);
        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setText(String.valueOf(value));
        et.setGravity(Gravity.START);
        root.addView(et);
        return et;
    }

    private static int parse(CharSequence s, int fallback) {
        try {
            return Integer.parseInt(s.toString().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void pickFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, REQ_PICK_FOLDER);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_FOLDER || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        // Keep read access across reboots; without this the wallpaper loses the folder.
        getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Set<String> folders = prefs.folders();
        folders.add(uri.toString());
        prefs.setFolders(folders);
        refreshFolders();
    }

    private void refreshFolders() {
        folderList.removeAllViews();
        Set<String> folders = prefs.folders();
        if (folders.isEmpty()) {
            TextView none = new TextView(this);
            none.setText(R.string.no_folders);
            folderList.addView(none);
            return;
        }
        for (String s : folders) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = new TextView(this);
            name.setText(Uri.decode(s.substring(s.lastIndexOf('/') + 1)));
            name.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            Button remove = new Button(this);
            remove.setText(R.string.remove_folder);
            remove.setOnClickListener(v -> {
                Set<String> now = prefs.folders();
                now.remove(s);
                prefs.setFolders(now);
                refreshFolders();
            });
            row.addView(name);
            row.addView(remove);
            folderList.addView(row);
        }
    }

    private void chooseTransitions() {
        List<Transitions.Spec> all = Transitions.ALL;
        String[] names = new String[all.size()];
        boolean[] checked = new boolean[all.size()];
        Set<String> off = prefs.disabledTransitions();
        for (int i = 0; i < all.size(); i++) {
            names[i] = all.get(i).name();
            checked[i] = !off.contains(String.valueOf(i));
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.transitions_on)
                .setMultiChoiceItems(names, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    Set<String> disabled = new HashSet<>();
                    boolean any = false;
                    for (int i = 0; i < checked.length; i++) {
                        if (!checked[i]) disabled.add(String.valueOf(i));
                        else any = true;
                    }
                    if (!any) {
                        Toast.makeText(this, "Keep at least one transition on", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    prefs.raw().edit().putStringSet(Prefs.KEY_DISABLED, disabled).apply();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void openWallpaperPicker() {
        Intent i = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
        i.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                new ComponentName(this, SlideshowWallpaperService.class));
        startActivity(i);
    }

    private interface Setter { void set(boolean value); }

    private interface TextAction { void run(CharSequence s); }

    private static final class SimpleWatcher implements android.text.TextWatcher {
        private final TextAction action;

        SimpleWatcher(TextAction action) { this.action = action; }

        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
        @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
        @Override public void afterTextChanged(android.text.Editable e) { action.run(e); }
    }
}
