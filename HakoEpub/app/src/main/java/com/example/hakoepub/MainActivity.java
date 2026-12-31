package com.example.hakoepub;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.view.*;
import android.widget.*;
import java.io.OutputStream;
import java.util.regex.*;

public class MainActivity extends Activity {
    static final int BG = 0xFFF3EAD8, CARD = 0xFFFFFAEF, LINE = 0xFFE0D1B3,
            TEXT = 0xFF453626, SOFT = 0xFF8A765C, ACCENT = 0xFFA87B4F;

    private EditText link;
    private TextView find, status;
    private ProgressBar bar;
    private LinearLayout list;
    private boolean busy;

    interface Job { void run() throws Exception; }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable box(int color, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView button(String s) {
        TextView b = text(s, 16, Color.WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(box(ACCENT, 0, 12));
        b.setPadding(dp(16), dp(12), dp(16), dp(12));
        b.setClickable(true);
        return b;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams space(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        return p;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | 0x10 /* thanh điều hướng sáng */);

        LinearLayout page = column();
        page.setPadding(dp(18), dp(18), dp(18), dp(18));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(getApplicationInfo().icon);
        header.addView(logo, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout titles = column();
        titles.setPadding(dp(12), 0, 0, 0);
        titles.addView(text("Hako EPUB", 22, TEXT, true));
        titles.addView(text("Tải truyện về đọc ngoại tuyến", 14, SOFT, false));
        header.addView(titles);
        page.addView(header);

        LinearLayout input = column();
        input.setBackground(box(CARD, LINE, 16));
        input.setPadding(dp(14), dp(14), dp(14), dp(14));
        input.addView(text("1. Dán link trang truyện", 15, TEXT, true));
        link = new EditText(this);
        link.setHint("https://docln.sbs/truyen/...");
        link.setSingleLine();
        link.setTextSize(15);
        link.setTextColor(TEXT);
        link.setHintTextColor(0xFFB3A187);
        link.setBackground(box(Color.WHITE, LINE, 10));
        link.setPadding(dp(12), dp(12), dp(12), dp(12));
        input.addView(link, space(10));

        LinearLayout actions = new LinearLayout(this);
        TextView paste = button("Dán");
        paste.setTextColor(ACCENT);
        paste.setBackground(box(CARD, ACCENT, 12));
        actions.addView(paste, new LinearLayout.LayoutParams(0, -2, 1));
        find = button("Tìm các tập");
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 2);
        wide.leftMargin = dp(10);
        actions.addView(find, wide);
        input.addView(actions, space(10));
        page.addView(input, space(18));

        status = text("", 14, TEXT, false);
        status.setVisibility(View.GONE);
        status.setBackground(box(0xFFEADBBE, 0, 12));
        status.setPadding(dp(14), dp(12), dp(14), dp(12));
        page.addView(status, space(14));
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        bar.setVisibility(View.GONE);
        page.addView(bar, space(6));

        list = column();
        page.addView(list, space(6));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFitsSystemWindows(true);
        scroll.addView(page);
        setContentView(scroll);

        paste.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                ClipboardManager c = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData data = c.getPrimaryClip();
                if (data != null && data.getItemCount() > 0)
                    link.setText(data.getItemAt(0).coerceToText(MainActivity.this).toString().trim());
            }
        });
        find.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                if (busy) return;
                final String url = link.getText().toString().trim();
                if (url.isEmpty()) {
                    say("Hãy dán link truyện trước.");
                    return;
                }
                list.removeAllViews();
                MainActivity.this.run(new Job() {
                    public void run() throws Exception {
                        final Hako.Novel novel = Hako.load(url);
                        runOnUiThread(new Runnable() { public void run() { show(novel); } });
                        say("Đã tìm thấy " + novel.volumes.size() + " tập.");
                    }
                });
            }
        });
    }

    private void show(final Hako.Novel novel) {
        list.addView(text(novel.title, 18, TEXT, true), space(10));
        list.addView(text("2. Chọn tập cần tải", 15, SOFT, false), space(4));
        for (final Hako.Volume v : novel.volumes) {
            LinearLayout card = new LinearLayout(this);
            card.setBackground(box(CARD, LINE, 16));
            card.setPadding(dp(12), dp(12), dp(12), dp(12));
            final ImageView cover = new ImageView(this);
            cover.setBackground(box(LINE, 0, 6));
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(cover, new LinearLayout.LayoutParams(dp(72), dp(104)));
            LinearLayout info = column();
            info.setPadding(dp(12), 0, 0, 0);
            info.addView(text(v.title, 16, TEXT, true));
            info.addView(text(v.chapters.size() + " mục", 13, SOFT, false), space(2));
            TextView get = button("Tải EPUB");
            get.setOnClickListener(new View.OnClickListener() {
                public void onClick(View x) {
                    MainActivity.this.run(new Job() {
                        public void run() throws Exception { save(novel, v); }
                    });
                }
            });
            info.addView(get, space(10));
            card.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            list.addView(card, space(12));
            loadCover(v, cover);
        }
    }

    private void loadCover(final Hako.Volume v, final ImageView view) {
        if (v.cover.isEmpty()) return;
        new Thread(new Runnable() {
            public void run() {
                try {
                    byte[] data = Hako.fetch(v.cover, v.chapters.get(0).url).bodyAsBytes();
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 2;
                    final Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
                    runOnUiThread(new Runnable() { public void run() { view.setImageBitmap(b); } });
                } catch (Exception e) {
                    // Không có bìa thì để ô trống.
                }
            }
        }).start();
    }

    private void save(Hako.Novel novel, Hako.Volume v) throws Exception {
        String name = (novel.title + " - " + v.title).replaceAll("[\\\\/:*?\"<>|]", " ");
        if (name.length() > 60) name = name.substring(0, 30) + " - " + name.substring(name.length() - 25);

        // Tên cột của MediaStore.Downloads (Android 10+).
        ContentValues values = new ContentValues();
        values.put("_display_name", name + ".epub");
        values.put("mime_type", "application/epub+zip");
        values.put("relative_path", Environment.DIRECTORY_DOWNLOADS + "/HakoEpub");
        values.put("is_pending", 1);
        Uri uri = getContentResolver().insert(Uri.parse("content://media/external/downloads"), values);
        if (uri == null) throw new java.io.IOException("Không tạo được file");

        try {
            int missing;
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                missing = Hako.build(novel, v, out, new Hako.Progress() {
                    public void show(String message) { progress(message); }
                });
            }
            values.clear();
            values.put("is_pending", 0);
            getContentResolver().update(uri, values, null, null);
            say("✓ Xong! File nằm trong Download/HakoEpub"
                    + (missing > 0 ? "\nThiếu " + missing + " ảnh." : ""));
        } catch (Exception e) {
            getContentResolver().delete(uri, null, null);
            throw e;
        }
    }

    private void progress(String message) {
        say(message);
        final Matcher m = Pattern.compile("(\\d+)/(\\d+)").matcher(message);
        if (!m.find()) return;
        runOnUiThread(new Runnable() {
            public void run() {
                bar.setMax(Integer.parseInt(m.group(2)));
                bar.setProgress(Integer.parseInt(m.group(1)) - 1);
                bar.setVisibility(View.VISIBLE);
            }
        });
    }

    private void run(final Job job) {
        if (busy) {
            Toast.makeText(this, "Đang tải, vui lòng chờ", Toast.LENGTH_SHORT).show();
            return;
        }
        busy = true;
        find.setAlpha(0.5f);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        say("Đang tải...");
        new Thread(new Runnable() {
            public void run() {
                try {
                    job.run();
                } catch (Exception e) {
                    say("Lỗi: " + e.getMessage());
                }
                runOnUiThread(new Runnable() {
                    public void run() {
                        busy = false;
                        find.setAlpha(1f);
                        bar.setVisibility(View.GONE);
                        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    }
                });
            }
        }).start();
    }

    private void say(final String message) {
        runOnUiThread(new Runnable() {
            public void run() {
                status.setText(message);
                status.setVisibility(View.VISIBLE);
            }
        });
    }
}
