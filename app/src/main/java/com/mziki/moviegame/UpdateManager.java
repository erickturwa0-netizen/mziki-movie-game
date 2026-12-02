package com.mziki.moviegame;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.provider.Settings;
import androidx.appcompat.app.AlertDialog;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

public final class UpdateManager {
    private static final String RELEASE_API = "https://api.github.com/repos/erickturwa0-netizen/mziki-movie-game/releases/latest";
    private static final String PREFS = "etuza_updates";
    private static final String DOWNLOAD_ID = "pending_apk_download";
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build();

    private UpdateManager() {}

    public static void check(Activity activity) {
        AlertDialog loading = new AlertDialog.Builder(activity)
                .setMessage("Checking ETUZA updates...")
                .setCancelable(false).create();
        loading.show();
        Request request = new Request.Builder().url(RELEASE_API)
                .header("Accept", "application/vnd.github+json").get().build();
        HTTP.newCall(request).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                activity.runOnUiThread(() -> {
                    if (!activity.isFinishing()) {
                        loading.dismiss();
                        new AlertDialog.Builder(activity).setTitle("Update check failed")
                                .setMessage("Could not reach GitHub. Check your internet and try again.")
                                .setPositiveButton("OK", null).show();
                    }
                });
            }
            @Override public void onResponse(Call call, Response response) throws IOException {
                String body = response.body() == null ? "" : response.body().string();
                response.close();
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing()) return;
                    loading.dismiss();
                    try {
                        JSONObject release = new JSONObject(body);
                        if (!response.isSuccessful()) throw new Exception("GitHub release unavailable");
                        String tag = release.optString("tag_name", "");
                        String latest = tag.startsWith("v") ? tag.substring(1) : tag;
                        if (compareVersions(latest, BuildConfig.VERSION_NAME) <= 0) {
                            new AlertDialog.Builder(activity).setTitle("ETUZA is up to date")
                                    .setMessage("You are using version " + BuildConfig.VERSION_NAME + ".")
                                    .setPositiveButton("OK", null).show();
                            return;
                        }
                        JSONArray assets = release.optJSONArray("assets");
                        String apkUrl = null;
                        if (assets != null) for (int i = 0; i < assets.length(); i++) {
                            JSONObject asset = assets.getJSONObject(i);
                            String name = asset.optString("name", "");
                            if (name.toLowerCase().endsWith(".apk")) {
                                apkUrl = asset.optString("browser_download_url", null);
                                break;
                            }
                        }
                        if (apkUrl == null || apkUrl.isEmpty()) {
                            new AlertDialog.Builder(activity).setTitle("Update found")
                                    .setMessage("Version " + latest + " is published, but its APK file is missing from GitHub Releases.")
                                    .setPositiveButton("OK", null).show();
                            return;
                        }
                        final String downloadUrl = apkUrl;
                        new AlertDialog.Builder(activity).setTitle("ETUZA update available")
                                .setMessage("New version " + latest + " is available. Download and install it now?")
                                .setNegativeButton("Later", null)
                                .setPositiveButton("DOWNLOAD & INSTALL", (d, w) -> download(activity, downloadUrl, latest))
                                .show();
                    } catch (Exception e) {
                        new AlertDialog.Builder(activity).setTitle("Update check failed")
                                .setMessage("GitHub has no published ETUZA release yet, or its release information is invalid.")
                                .setPositiveButton("OK", null).show();
                    }
                });
            }
        });
    }

    private static int compareVersions(String a, String b) {
        String[] x = a.split("[.-]"), y = b.split("[.-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int xi = i < x.length ? number(x[i]) : 0;
            int yi = i < y.length ? number(y[i]) : 0;
            if (xi != yi) return Integer.compare(xi, yi);
        }
        return 0;
    }
    private static int number(String value) {
        try { return Integer.parseInt(value.replaceAll("[^0-9].*$", "")); }
        catch (Exception ignored) { return 0; }
    }

    private static void download(Activity activity, String url, String version) {
        try {
            DownloadManager manager = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            request.setTitle("ETUZA Downloader " + version);
            request.setDescription("Downloading app update");
            request.setMimeType("application/vnd.android.package-archive");
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalFilesDir(activity, Environment.DIRECTORY_DOWNLOADS, "etuza-update-" + version + ".apk");
            long id = manager.enqueue(request);
            activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(DOWNLOAD_ID, id).apply();
            new AlertDialog.Builder(activity).setTitle("Downloading update")
                    .setMessage("The APK is downloading in the background. Android will ask you to confirm installation when it finishes.")
                    .setPositiveButton("OK", null).show();
        } catch (Exception e) {
            new AlertDialog.Builder(activity).setTitle("Download failed")
                    .setMessage("Could not start APK download. Please try again.")
                    .setPositiveButton("OK", null).show();
        }
    }

    public static void handleDownloadComplete(Activity activity, long completedId) {
        long pending = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(DOWNLOAD_ID, -1);
        if (pending != completedId) return;
        DownloadManager manager = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
        Uri apk = manager.getUriForDownloadedFile(completedId);
        if (apk == null) {
            new AlertDialog.Builder(activity).setTitle("Download failed")
                    .setMessage("The update APK could not be downloaded completely.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(activity).setTitle("Allow app installation")
                    .setMessage("Allow ETUZA to install updates from this source in Android settings, then return to ETUZA.")
                    .setPositiveButton("Open settings", (d, w) -> {
                        Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + activity.getPackageName()));
                        activity.startActivity(settings);
                    }).setNegativeButton("Cancel", null).show();
            return;
        }
        install(activity, apk);
    }

    public static void installPending(Activity activity) {
        long id = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(DOWNLOAD_ID, -1);
        if (id < 0) return;
        DownloadManager manager = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
        Uri apk = manager.getUriForDownloadedFile(id);
        if (apk != null && (android.os.Build.VERSION.SDK_INT < 26 || activity.getPackageManager().canRequestPackageInstalls()))
            install(activity, apk);
    }

    private static void install(Activity activity, Uri apk) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(DOWNLOAD_ID).apply();
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(apk, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(intent);
    }
}
