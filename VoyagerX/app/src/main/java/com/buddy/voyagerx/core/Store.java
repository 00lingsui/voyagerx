package com.buddy.voyagerx.core;

import android.util.Log;

import com.buddy.voyagerx.data.Models;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * 本地数据仓库：单文件 JSON（voyager_store.json）。
 * 没有引入 Room / SQLite，目的是让备份与迁移只用一个文件。
 */
public final class Store {

    private static final String TAG = "VoyagerX/Store";

    /** 最多保留的对话快照数 */
    public static final int MAX_CONV = 300;
    /** 单个快照最多保留的消息数 */
    public static final int MAX_MSG = 600;

    public final List<Models.Conv> conversations = new ArrayList<>();
    public final List<Models.Prompt> prompts = new ArrayList<>();
    public final List<String> folders = new ArrayList<>();

    public boolean autoSnapshot = true;
    public boolean bubbleVisible = true;

    // ---------------------------------------------------------------- load

    public static Store load(File f) {
        Store s = new Store();
        try {
            if (f != null && f.exists()) {
                JSONObject o = new JSONObject(read(f));
                s.autoSnapshot = o.optBoolean("autoSnapshot", true);
                s.bubbleVisible = o.optBoolean("bubbleVisible", true);

                JSONArray folders = o.optJSONArray("folders");
                if (folders != null) {
                    for (int i = 0; i < folders.length(); i++) {
                        s.folders.add(folders.optString(i, ""));
                    }
                }

                JSONArray prompts = o.optJSONArray("prompts");
                if (prompts != null) {
                    for (int i = 0; i < prompts.length(); i++) {
                        JSONObject p = prompts.optJSONObject(i);
                        if (p == null) {
                            continue;
                        }
                        Models.Prompt item = new Models.Prompt();
                        item.id = p.optString("id", UUID.randomUUID().toString());
                        item.title = p.optString("title", "");
                        item.content = p.optString("content", "");
                        s.prompts.add(item);
                    }
                }

                JSONArray convs = o.optJSONArray("conversations");
                if (convs != null) {
                    for (int i = 0; i < convs.length(); i++) {
                        Models.Conv c = convFromJson(convs.optJSONObject(i));
                        if (c != null) {
                            s.conversations.add(c);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "load store failed, start empty", t);
        }
        if (s.folders.isEmpty()) {
            s.folders.add("默认");
        }
        return s;
    }

    private static Models.Conv convFromJson(JSONObject o) {
        if (o == null) {
            return null;
        }
        Models.Conv c = new Models.Conv();
        c.id = o.optString("id", UUID.randomUUID().toString());
        c.title = o.optString("title", "");
        c.createdAt = o.optLong("createdAt", 0L);
        c.updatedAt = o.optLong("updatedAt", c.createdAt);
        c.starred = o.optBoolean("starred", false);
        c.folder = o.optString("folder", "");

        JSONArray msgs = o.optJSONArray("messages");
        if (msgs != null) {
            for (int i = 0; i < msgs.length(); i++) {
                JSONObject m = msgs.optJSONObject(i);
                if (m == null) {
                    continue;
                }
                Models.Msg msg = new Models.Msg();
                msg.role = m.optString("role", "model");
                msg.text = m.optString("text", "");
                msg.time = m.optLong("time", 0L);
                c.messages.add(msg);
            }
        }
        return c;
    }

    // ---------------------------------------------------------------- save

    public synchronized boolean save(File f) {
        try {
            JSONObject root = toJson();
            write(f, root.toString());
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "save store failed", t);
            return false;
        }
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("version", 1);
            o.put("autoSnapshot", autoSnapshot);
            o.put("bubbleVisible", bubbleVisible);

            JSONArray fa = new JSONArray();
            for (String s : folders) {
                fa.put(s);
            }
            o.put("folders", fa);

            JSONArray pa = new JSONArray();
            for (Models.Prompt p : prompts) {
                JSONObject j = new JSONObject();
                j.put("id", p.id);
                j.put("title", p.title);
                j.put("content", p.content);
                pa.put(j);
            }
            o.put("prompts", pa);

            JSONArray ca = new JSONArray();
            for (Models.Conv c : conversations) {
                JSONObject j = new JSONObject();
                j.put("id", c.id);
                j.put("title", c.title);
                j.put("createdAt", c.createdAt);
                j.put("updatedAt", c.updatedAt);
                j.put("starred", c.starred);
                j.put("folder", c.folder);
                JSONArray ma = new JSONArray();
                for (Models.Msg m : c.messages) {
                    JSONObject mj = new JSONObject();
                    mj.put("role", m.role);
                    mj.put("text", m.text);
                    mj.put("time", m.time);
                    ma.put(mj);
                }
                j.put("messages", ma);
                ca.put(j);
            }
            o.put("conversations", ca);
        } catch (Throwable ignored) {
        }
        return o;
    }

    // ---------------------------------------------------------------- ops

    /** 写入（或合并）一个快照；返回最终落库的 Conv */
    public synchronized Models.Conv put(Models.Conv incoming) {
        if (incoming == null) {
            return null;
        }
        if (incoming.id == null || incoming.id.isEmpty()) {
            incoming.id = UUID.randomUUID().toString();
        }
        if (incoming.createdAt == 0L) {
            incoming.createdAt = System.currentTimeMillis();
        }
        incoming.updatedAt = System.currentTimeMillis();
        if (incoming.messages.size() > MAX_MSG) {
            incoming.messages = new ArrayList<>(incoming.messages.subList(0, MAX_MSG));
        }

        // 同尾消息的快照视为同一轮对话，就地更新而不是新增
        String tail = incoming.messages.isEmpty() ? "" : incoming.messages.get(incoming.messages.size() - 1).text;
        Iterator<Models.Conv> it = conversations.iterator();
        while (it.hasNext()) {
            Models.Conv old = it.next();
            String oldTail = old.messages.isEmpty() ? "" : old.messages.get(old.messages.size() - 1).text;
            boolean sameTail = !tail.isEmpty() && tail.equals(oldTail);
            boolean sameHead = !incoming.messages.isEmpty() && !old.messages.isEmpty()
                    && incoming.messages.get(0).text.equals(old.messages.get(0).text);
            boolean recent = Math.abs(incoming.updatedAt - old.updatedAt) < 30 * 60 * 1000L;
            if ((sameTail && recent) || (sameHead && sameTail)) {
                it.remove();
                incoming.id = old.id;
                incoming.createdAt = old.createdAt;
                incoming.starred = old.starred;
                if (old.folder != null && !old.folder.isEmpty()) {
                    incoming.folder = old.folder;
                }
                break;
            }
        }

        conversations.add(0, incoming);
        while (conversations.size() > MAX_CONV) {
            conversations.remove(conversations.size() - 1);
        }
        return incoming;
    }

    public synchronized Models.Conv findById(String id) {
        if (id == null) {
            return null;
        }
        for (Models.Conv c : conversations) {
            if (id.equals(c.id)) {
                return c;
            }
        }
        return null;
    }

    public synchronized void remove(String id) {
        Iterator<Models.Conv> it = conversations.iterator();
        while (it.hasNext()) {
            if (id.equals(it.next().id)) {
                it.remove();
                return;
            }
        }
    }

    public synchronized void addFolder(String name) {
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        String n = name.trim();
        if (!folders.contains(n)) {
            folders.add(n);
        }
    }

    // ---------------------------------------------------------------- io

    public static String read(File f) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (InputStreamReader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) > 0) {
                sb.append(buf, 0, n);
            }
        }
        return sb.toString();
    }

    /** 先写临时文件再原子替换，避免进程被杀时写坏主文件 */
    public static void write(File f, String content) throws Exception {
        File parent = f.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        File tmp = new File(parent, f.getName() + ".tmp");
        try (FileOutputStream os = new FileOutputStream(tmp, false)) {
            os.write(content.getBytes(StandardCharsets.UTF_8));
            os.flush();
            os.getFD().sync();
        }
        if (!tmp.renameTo(f)) {
            throw new java.io.IOException("rename failed: " + tmp.getAbsolutePath());
        }
    }
}
