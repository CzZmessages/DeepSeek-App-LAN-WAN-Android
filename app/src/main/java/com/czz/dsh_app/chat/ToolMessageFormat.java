package com.czz.dsh_app.chat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 工具调用/结果的展示格式。实时回调（ChatViewModel）与历史回填（DshHostTransport）共用，
 * 避免两处格式漂移。
 */
public final class ToolMessageFormat {

    private ToolMessageFormat() {
    }

    public static String call(String name, String arguments) {
        return name + " · 运行中\n" + argumentSummary(arguments);
    }

    public static String result(String name, String arguments, String text, boolean error) {
        String output = text == null ? "" : text.trim();
        if (output.isEmpty()) {
            output = error ? "工具执行失败" : "无输出";
        }
        return name + (error ? " · 失败" : " · 成功") + "\n"
                + argumentSummary(arguments) + "\n结果：" + shorten(output, 400);
    }

    public static String argumentSummary(String arguments) {
        if (arguments == null || arguments.isEmpty()) {
            return "参数：—";
        }
        try {
            JsonObject object = JsonParser.parseString(arguments).getAsJsonObject();
            for (String key : new String[]{"command", "path", "file_path", "query", "description"}) {
                if (object.has(key) && !object.get(key).isJsonNull()) {
                    String value = object.get(key).getAsString();
                    if (!value.isEmpty()) {
                        return "参数：" + shorten(value, 180);
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // 不是 JSON 就按原文截断。
        }
        return "参数：" + shorten(arguments, 180);
    }

    public static String shorten(String text, int max) {
        String value = text.replace("\r", "").trim();
        return value.length() <= max ? value : value.substring(0, max) + "…";
    }
}
