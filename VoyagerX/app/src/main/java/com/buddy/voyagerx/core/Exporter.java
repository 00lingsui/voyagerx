package com.buddy.voyagerx.core;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.Log;

import com.buddy.voyagerx.VoyagerModule;
import com.buddy.voyagerx.data.Models;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 导出：Markdown / JSON / 长图 PNG。
 * 优先写 MediaStore 公共目录（Downloads、Pictures），失败则退回 App 私有外部目录。
 */
public final class Exporter {

    private static final String TAG = VoyagerModule.TAG;
    private static final String DIR_DOWNLOAD = "VoyagerX";
    private static final String DIR_PICTURE = "VoyagerX";

    public static final int IMG_WIDTH = 900;
    /** 长图最大高度，超过则截断（避免 Bitmap 占用内存过大） */
    public static final int IMG_MAX_HEIGHT = 9000;

    private Exporter() {
    }

    // ------------------------------------------------------------ 文本格式

    public static String toMarkdown(Models.Conv c) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(c.title == null || c.title.isEmpty() ? "未命名对话" : c.title).append("\n\n");
        sb.append("> VoyagerX 导出 · ").append(fmt(c.updatedAt)).append(" · ").append(c.size()).append(" 条消息\n\n");
        if (c.messages != null) {
            for (Models.Msg m : c.messages) {
                sb.append("## ").append(m.isUser() ? "我" : "Gemini").append("\n\n");
                sb.append(m.text).append("\n\n");
            }
        }
        return sb.toString();
    }

    public static String toJson(Models.Conv c) {
        JSONObject o = new JSONObject();
        try {
            o.put("id", c.id);
            o.put("title", c.title);
            o.put("createdAt", c.createdAt);
            o.put("updatedAt", c.updatedAt);
            o.put("starred", c.starred);
            o.put("folder", c.folder);
            JSONArray a = new JSONArray();
            if (c.messages != null) {
                for (Models.Msg m : c.messages) {
                    JSONObject mj = new JSONObject();
                    mj.put("role", m.role);
                    mj.put("text", m.text);
                    mj.put("time", m.time);
                    a.put(mj);
                }
            }
            o.put("messages", a);
        } catch (Throwable ignored) {
        }
        return o.toString(2);
    }

    public static String toJson(Store store, List<Models.Conv> convs) {
        JSONObject o = new JSONObject();
        try {
            o.put("exportedAt", System.currentTimeMillis());
            o.put("source", "VoyagerX");
            JSONArray a = new JSONArray();
            for (Models.Conv c : convs) {
                a.put(new JSONObject(toJson(c)));
            }
            o.put("conversations", a);
            if (store != null) {
                JSONArray p = new JSONArray();
                for (Models.Prompt pr : store.prompts) {
                    JSONObject pj = new JSONObject();
                    pj.put("id", pr.id);
                    pj.put("title", pr.title);
                    pj.put("content", pr.content);
                    p.put(pj);
                }
                o.put("prompts", p);
            }
        } catch (Throwable ignored) {
        }
        return o.toString(2);
    }

    // ------------------------------------------------------------ 长图渲染

    /**
     * 把对话重排成一张长图。注意：这是对已提取文本的重排版，
     * 不是对 App 界面的截图（Compose 界面无法可靠地整屏截取）。
     */
    public static Bitmap renderLongImage(Models.Conv c) {
        int pad = 48;
        int inner = 28;
        int textW = IMG_WIDTH - pad * 2 - inner * 2;

        TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        titlePaint.setColor(0xFF111418);
        titlePaint.setTextSize(40f);
        titlePaint.setFakeBoldText(true);

        TextPaint labelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        labelPaint.setColor(0xFF6B7280);
        labelPaint.setTextSize(26f);

        TextPaint bodyPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        bodyPaint.setColor(0xFF1F2328);
        bodyPaint.setTextSize(30f);

        List<StaticLayout> layouts = new ArrayList<>();
        List<StaticLayout> labelLayouts = new ArrayList<>();
        List<Boolean> roles = new ArrayList<>();

        String title = (c.title == null || c.title.isEmpty()) ? "未命名对话" : c.title;
        StaticLayout titleLayout = build(title, titlePaint, IMG_WIDTH - pad * 2);
        int height = pad + titleLayout.getHeight() + 16;

        StaticLayout metaLayout = build("VoyagerX · " + fmt(c.updatedAt) + " · " + c.size() + " 条",
                labelPaint, IMG_WIDTH - pad * 2);
        height += metaLayout.getHeight() + 28;

        boolean truncated = false;
        if (c.messages != null) {
            for (Models.Msg m : c.messages) {
                StaticLayout label = build(m.isUser() ? "我" : "Gemini", labelPaint, textW);
                StaticLayout body = build(m.text == null ? "" : m.text, bodyPaint, textW);
                int blockH = label.getHeight() + 8 + body.getHeight() + inner * 2 + 20;
                if (height + blockH > IMG_MAX_HEIGHT) {
                    truncated = true;
                    break;
                }
                layouts.add(body);
                labelLayouts.add(label);
                roles.add(m.isUser());
                height += blockH;
            }
        }
        if (truncated) {
            height += 80;
        }
        height += pad;

        Bitmap bmp = Bitmap.createBitmap(IMG_WIDTH, Math.max(height, 400), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        canvas.drawColor(Color.WHITE);

        int y = pad;
        canvas.save();
        canvas.translate(pad, y);
        titleLayout.draw(canvas);
        canvas.restore();
        y += titleLayout.getHeight() + 16;

        canvas.save();
        canvas.translate(pad, y);
        metaLayout.draw(canvas);
        canvas.restore();
        y += metaLayout.getHeight() + 28;

        Paint userCard = new Paint(Paint.ANTI_ALIAS_FLAG);
        userCard.setColor(0xFFE8F0FE);
        Paint modelCard = new Paint(Paint.ANTI_ALIAS_FLAG);
        modelCard.setColor(0xFFF4F5F7);

        for (int i = 0; i < layouts.size(); i++) {
            StaticLayout body = layouts.get(i);
            StaticLayout label = labelLayouts.get(i);
            boolean user = roles.get(i);
            int cardH = label.getHeight() + 8 + body.getHeight() + inner * 2;
            RectF rect = new RectF(pad, y, IMG_WIDTH - pad, y + cardH);
            canvas.drawRoundRect(rect, 24, 24, user ? userCard : modelCard);
            canvas.save();
            canvas.translate(pad + inner, y + inner);
            label.draw(canvas);
            canvas.translate(0, label.getHeight() + 8);
            body.draw(canvas);
            canvas.restore();
            y += cardH + 20;
        }

        if (truncated) {
            StaticLayout tail = build("（内容过长，已截断）", labelPaint, IMG_WIDTH - pad * 2);
            canvas.save();
            canvas.translate(pad, y + 20);
            tail.draw(canvas);
            canvas.restore();
        }
        return bmp;
    }

    private static StaticLayout build(String text, TextPaint paint, int width) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, Math.max(width, 100))
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(6f, 1.0f)
                .setIncludePad(false)
                .build();
    }

    // ------------------------------------------------------------ 落盘

    public static Uri saveMarkdown(Context ctx, Models.Conv c) {
        return saveText(ctx, safeName(c.title) + ".md", "text/markdown", toMarkdown(c));
    }

    public static Uri saveJson(Context ctx, Store store, List<Models.Conv> convs) {
        String name = convs.size() == 1
                ? safeName(convs.get(0).title) + ".json"
                : "voyagerx-export-" + stamp() + ".json";
        return saveText(ctx, name, "application/json", toJson(store, convs));
    }

    public static Uri savePng(Context ctx, Models.Conv c) {
        Bitmap bmp = renderLongImage(c);
        String name = safeName(c.title) + "-" + stamp() + ".png";
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                cv.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + File.separator + DIR_PICTURE);
                cv.put(MediaStore.Images.Media.IS_PENDING, 1);
                Uri uri = ctx.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                if (uri != null) {
                    try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
                    }
                    cv.clear();
                    cv.put(MediaStore.Images.Media.IS_PENDING, 0);
                    ctx.getContentResolver().update(uri, cv, null, null);
                    return uri;
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "MediaStore png failed, fallback", t);
        }
        // 兜底：App 私有外部目录
        try {
            File dir = new File(VoyagerRuntime.resolveDir(ctx), "export");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File f = new File(dir, name);
            try (FileOutputStream os = new FileOutputStream(f)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
            }
            return Uri.fromFile(f);
        } catch (Throwable t) {
            Log.e(TAG, "png fallback failed", t);
            return null;
        }
    }

    public static Uri saveText(Context ctx, String name, String mime, String content) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(MediaStore.Downloads.MIME_TYPE, mime);
                cv.put(MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + File.separator + DIR_DOWNLOAD);
                cv.put(MediaStore.Downloads.IS_PENDING, 1);
                Uri uri = ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri != null) {
                    try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
                        os.write(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    cv.clear();
                    cv.put(MediaStore.Downloads.IS_PENDING, 0);
                    ctx.getContentResolver().update(uri, cv, null, null);
                    return uri;
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "MediaStore text failed, fallback", t);
        }
        try {
            File dir = new File(VoyagerRuntime.resolveDir(ctx), "export");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File f = new File(dir, name);
            Store.write(f, content);
            return Uri.fromFile(f);
        } catch (Throwable t) {
            Log.e(TAG, "text fallback failed", t);
            return null;
        }
    }

    // ------------------------------------------------------------ 工具

    /** 文件名安全化：只保留字母（含中日韩）、数字、点、下划线与连字符 */
    private static final String ILLEGAL_NAME_CHARS = "[^\\p{L}\\p{N}\\p{Pd}._]";

    private static String safeName(String raw) {
        String s = (raw == null || raw.trim().isEmpty()) ? "conversation" : raw.trim();
        s = s.replaceAll(ILLEGAL_NAME_CHARS, "_");
        if (s.length() > 60) {
            s = s.substring(0, 60);
        }
        return s;
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.getDefault()).format(new Date());
    }

    public static String fmt(long millis) {
        if (millis <= 0) {
            return "-";
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(millis));
    }

    public static String dayLabel(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date(millis));
    }
}
