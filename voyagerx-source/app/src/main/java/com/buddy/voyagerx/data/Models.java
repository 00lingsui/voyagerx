package com.buddy.voyagerx.data;

import java.util.ArrayList;
import java.util.List;

/** 数据模型集中放置，避免多文件重复定义。 */
public final class Models {

    private Models() {
    }

    /** 一条消息。role: "user" | "model" */
    public static final class Msg {
        public String role = "model";
        public String text = "";
        public long time = 0L;

        public Msg() {
        }

        public Msg(String role, String text) {
            this.role = role;
            this.text = text;
            this.time = System.currentTimeMillis();
        }

        public boolean isUser() {
            return "user".equals(role);
        }
    }

    /** 一次对话快照 */
    public static final class Conv {
        public String id = "";
        public String title = "";
        public long createdAt = 0L;
        public long updatedAt = 0L;
        public boolean starred = false;
        public String folder = "";
        public List<Msg> messages = new ArrayList<>();

        public int size() {
            return messages == null ? 0 : messages.size();
        }

        public String preview() {
            if (messages == null || messages.isEmpty()) {
                return "";
            }
            String t = messages.get(0).text;
            return t.length() > 60 ? t.substring(0, 60) + "…" : t;
        }
    }

    /** 提示词条目 */
    public static final class Prompt {
        public String id = "";
        public String title = "";
        public String content = "";
    }
}
