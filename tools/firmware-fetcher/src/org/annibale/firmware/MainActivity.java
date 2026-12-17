package org.annibale.firmware;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public final class MainActivity extends Activity {
    private static final String FILE_NAME = "s24u-amss20.bin";
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView log;
    private Button start;
    private ScrollView scroll;
    private Recipe recipe;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (20 * density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(0xFFFFFFFF);

        TextView title = new TextView(this);
        title.setText("K90 AirDrop 固件获取");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTextColor(0xFF111111);
        root.addView(title);

        TextView desc = new TextView(this);
        desc.setText("从三星官方服务器获取 REDMI K90 AirDrop 模块所需的 S24 Ultra 固件。\n\n"
                + "本应用不包含固件；获取后会先校验 SHA-256，再保存到手机的 Download 文件夹"
                + "（文件名 s24u-amss20.bin）。需要联网，不需要 root。");
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        desc.setTextColor(0xFF333333);
        desc.setPadding(0, (int) (8 * density), 0, (int) (12 * density));
        root.addView(desc);

        start = new Button(this);
        start.setText("开始获取固件");
        root.addView(start);

        scroll = new ScrollView(this);
        log = new TextView(this);
        log.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        log.setTypeface(Typeface.MONOSPACE);
        log.setTextColor(0xFF222222);
        log.setPadding(0, (int) (10 * density), 0, 0);
        scroll.addView(log);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        try {
            recipe = Recipe.parse(new String(readAll(getAssets().open("recipe.json")), "UTF-8"));
        } catch (Exception e) {
            append("内置位置文件读取失败：" + e.getMessage());
            start.setEnabled(false);
            return;
        }
        start.setOnClickListener(v -> startFetch());
    }

    private void startFetch() {
        start.setEnabled(false);
        log.setText("");
        append("准备获取固件，正在连接三星官方服务器...");
        new Thread(() -> {
            try {
                byte[] firmware = FirmwareFetcher.fetch(recipe, this::append);
                append("SHA-256 校验通过：" + FirmwareFetcher.sha256Hex(firmware));
                saveToDownloads(firmware);
                append("\n已保存到 Download/" + FILE_NAME);
                append("现在打开 KernelSU / SukiSU 管理器，刷入模块 ZIP；安装器会自动导入这份固件。");
                main.post(() -> start.setEnabled(true));
            } catch (Throwable error) {
                append("\n获取失败：" + (error.getMessage() != null ? error.getMessage() : error.toString()));
                main.post(() -> start.setEnabled(true));
            }
        }, "firmware-fetcher").start();
    }

    private void append(String text) {
        main.post(() -> {
            log.append(text == null ? "" : text);
            if (text == null || !text.endsWith("\n")) log.append("\n");
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    private void saveToDownloads(byte[] data) throws IOException {
        ContentResolver resolver = getContentResolver();
        Uri collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String relativePath = Environment.DIRECTORY_DOWNLOADS + "/";
        Uri existing = null;
        try (Cursor cursor = resolver.query(collection, new String[]{MediaStore.Downloads._ID},
                MediaStore.Downloads.DISPLAY_NAME + "=? AND " + MediaStore.Downloads.RELATIVE_PATH + "=?",
                new String[]{FILE_NAME, relativePath}, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                existing = ContentUris.withAppendedId(collection, cursor.getLong(0));
            }
        } catch (Exception ignored) {
        }
        if (existing != null) {
            try (OutputStream out = resolver.openOutputStream(existing, "wt")) {
                if (out != null) {
                    out.write(data);
                    out.flush();
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.Downloads.IS_PENDING, 0);
                    resolver.update(existing, done, null, null);
                    return;
                }
            } catch (Exception ignored) {
                try {
                    resolver.delete(existing, null, null);
                } catch (Exception ignored2) {
                }
            }
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, FILE_NAME);
        values.put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream");
        values.put(MediaStore.Downloads.RELATIVE_PATH, relativePath);
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = resolver.insert(collection, values);
        if (uri == null) throw new IOException("无法在 Download 中创建文件（存储空间不足或没有权限）");
        try {
            try (OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) throw new IOException("无法写入 Download");
                out.write(data);
                out.flush();
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.Downloads.IS_PENDING, 0);
            resolver.update(uri, done, null, null);
        } catch (Exception e) {
            try {
                resolver.delete(uri, null, null);
            } catch (Exception ignored) {
            }
            throw e instanceof IOException ? (IOException) e : new IOException(e.getMessage());
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream input = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = input.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
