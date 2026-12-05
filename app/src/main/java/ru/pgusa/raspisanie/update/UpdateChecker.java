package ru.pgusa.raspisanie.update;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

import ru.pgusa.raspisanie.BuildConfig;
import ru.pgusa.raspisanie.data.Http;

public final class UpdateChecker {

    public interface Callback {
        void onResult(String version, String apkUrl);
    }

    public interface Status {
        void onStatus(String text);
    }

    private UpdateChecker() {
    }

    public static boolean enabled() {
        return BuildConfig.GITHUB_REPO != null && !BuildConfig.GITHUB_REPO.isEmpty();
    }

    public static void checkLatest(Callback callback) {
        checkLatest(callback, null);
    }

    public static void checkLatest(Callback callback, Status status) {
        if (!enabled()) {
            if (status != null) status.onStatus("Автообновление отключено");
            return;
        }
        try {
            String json = Http.getText("https://api.github.com/repos/" + BuildConfig.GITHUB_REPO + "/releases/latest");
            JSONObject release = new JSONObject(json);
            String tag = release.optString("tag_name", "").replaceFirst("^[vV]", "");
            if (tag.isEmpty() || !isNewer(tag, BuildConfig.VERSION_NAME)) {
                if (status != null) status.onStatus("У вас последняя версия " + BuildConfig.VERSION_NAME);
                return;
            }
            JSONArray assets = release.optJSONArray("assets");
            String url = "";
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.getJSONObject(i);
                    String name = asset.optString("name", "");
                    if (name.toLowerCase().endsWith(".apk")) {
                        url = asset.optString("browser_download_url", "");
                        break;
                    }
                }
            }
            if (url.isEmpty()) {
                if (status != null) status.onStatus("В релизе нет APK");
                return;
            }
            callback.onResult(tag, url);
        } catch (Exception apiError) {
            String tag = latestTagByHtml();
            if (!tag.isEmpty()) {
                if (!isNewer(tag, BuildConfig.VERSION_NAME)) {
                    if (status != null) status.onStatus("У вас последняя версия " + BuildConfig.VERSION_NAME);
                    return;
                }
                String version = tag.replaceFirst("^[vV]", "");
                String url = "https://github.com/" + BuildConfig.GITHUB_REPO + "/releases/download/" + tag
                        + "/Raspisanie-PGU-" + version + ".apk";
                callback.onResult(tag, url);
                return;
            }
            if (status != null) status.onStatus("Не удалось проверить обновления: нет связи с GitHub");
        }
    }

    private static String latestTagByHtml() {
        try {
            String location = Http.redirectLocation("https://github.com/" + BuildConfig.GITHUB_REPO + "/releases/latest");
            if (location == null) return "";
            int idx = location.lastIndexOf("/tag/");
            if (idx < 0) return "";
            String tag = location.substring(idx + 5).trim();
            int cut = tag.indexOf(63);
            if (cut > 0) tag = tag.substring(0, cut);
            cut = tag.indexOf(35);
            if (cut > 0) tag = tag.substring(0, cut);
            return tag;
        } catch (Exception e) {
            return "";
        }
    }

    public static boolean isNewer(String remote, String current) {
        String[] a = remote.split("\\.");
        String[] b = current.split("\\.");
        int n = Math.max(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int x = i < a.length ? parse(a[i]) : 0;
            int y = i < b.length ? parse(b[i]) : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    private static int parse(String value) {
        StringBuilder digits = new StringBuilder();
        for (char c : value.toCharArray()) {
            if (Character.isDigit(c)) digits.append(c);
            else break;
        }
        if (digits.length() == 0) return 0;
        return Integer.parseInt(digits.toString());
    }

    public static File download(Context context, String url) throws IOException {
        byte[] data = Http.get(url);
        File file = new File(context.getCacheDir(), "update.apk");
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(data);
        }
        return file;
    }

    public static Intent installIntent(Context context, File apk) {
        Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", apk);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return intent;
    }
}
