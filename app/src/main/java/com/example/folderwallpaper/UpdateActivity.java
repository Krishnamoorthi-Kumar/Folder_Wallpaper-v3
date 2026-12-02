package com.example.folderwallpaper;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Checks the newest GitHub release, downloads its APK, and hands it to Android's installer.
 * Release tags look like "v42", where 42 is the build number (the versionCode).
 */
public class UpdateActivity extends Activity {

    private static final String LATEST_API =
            "https://api.github.com/repos/Krishnamoorthi-Kumar/Folder-Wallpaper-v1/releases/latest";
    private static final String APK_NAME = "FolderWallpaper.apk";

    private TextView status;
    private Button action;
    private String apkUrl;
    private long downloadId = -1;

    private final BroadcastReceiver downloadDone = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
            if (id == downloadId) onDownloaded(id);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 48, 48, 48);

        status = new TextView(this);
        status.setTextSize(16);
        status.setPadding(0, 0, 0, 32);
        root.addView(status);

        action = new Button(this);
        action.setText("Check for update");
        action.setOnClickListener(v -> check());
        root.addView(action);

        setContentView(root);
        status.setText("Installed build: " + installedVersion());

        ContextCompat.registerReceiver(this, downloadDone,
                new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(downloadDone);
        } catch (IllegalArgumentException ignored) {
            // already unregistered
        }
        super.onDestroy();
    }

    private long installedVersion() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionCode;
        } catch (Exception e) {
            return -1;
        }
    }

    private void check() {
        status.setText("Checking for updates...");
        action.setEnabled(false);

        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(LATEST_API).openConnection();
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setConnectTimeout(10000);
                c.setReadTimeout(10000);
                if (c.getResponseCode() == 404) throw new Exception("no release published yet");

                JSONObject rel = new JSONObject(read(c.getInputStream()));
                long latest = Long.parseLong(rel.getString("tag_name").replaceAll("[^0-9]", ""));

                String url = null;
                JSONArray assets = rel.getJSONArray("assets");
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.getString("name").endsWith(".apk")) url = a.getString("browser_download_url");
                }
                if (url == null) throw new Exception("latest release has no APK");

                String found = url;
                long mine = installedVersion();
                runOnUiThread(() -> onChecked(mine, latest, found));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    status.setText("Check failed: " + e.getMessage());
                    action.setEnabled(true);
                });
            }
        }).start();
    }

    private void onChecked(long mine, long latest, String url) {
        apkUrl = url;
        action.setEnabled(true);
        if (latest > mine) {
            status.setText("New version (build " + latest + ") is ready. You have build " + mine + ".");
            action.setText("Download and install");
            action.setOnClickListener(v -> download());
        } else {
            status.setText("You have the latest version (build " + mine + ").");
            action.setText("Check again");
            action.setOnClickListener(v -> check());
        }
    }

    private void download() {
        File old = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), APK_NAME);
        if (old.exists()) old.delete();

        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(apkUrl))
                .setTitle("Folder Wallpaper update")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, APK_NAME);

        DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        downloadId = dm.enqueue(req);
        action.setEnabled(false);
        status.setText("Downloading... keep this screen open. The installer opens when it finishes.");
    }

    private void onDownloaded(long id) {
        DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        try (Cursor c = dm.query(new DownloadManager.Query().setFilterById(id))) {
            if (c == null || !c.moveToFirst()
                    || c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    != DownloadManager.STATUS_SUCCESSFUL) {
                status.setText("Download failed. Check your connection and try again.");
                action.setEnabled(true);
                return;
            }
        }
        install();
    }

    private void install() {
        // Android 8+ asks for "Install unknown apps" permission for this app the first time.
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            status.setText("Allow installs from this app, then come back and tap Install.");
            action.setText("Install");
            action.setEnabled(true);
            action.setOnClickListener(v -> install());
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())));
            return;
        }

        File f = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), APK_NAME);
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
        Intent i = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    private static String read(InputStream in) throws Exception {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            return sb.toString();
        }
    }
}
