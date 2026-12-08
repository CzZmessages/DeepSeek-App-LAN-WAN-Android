package com.czz.dsh_app.ui;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 会话列表里的“最近活动”时间：刚刚 / N 分钟前 / 今天 HH:mm / 昨天 HH:mm / M月d日 HH:mm / yyyy-MM-dd。
 * 纯函数，便于单元测试；时间戳为 0 表示 Host 没给，返回空串让调用方隐藏。
 */
public final class RelativeTime {

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private RelativeTime() {
    }

    public static String format(long timestamp) {
        return format(timestamp, System.currentTimeMillis());
    }

    static String format(long timestamp, long now) {
        if (timestamp <= 0) {
            return "";
        }
        long delta = Math.max(0L, now - timestamp);
        if (delta < 60_000L) {
            return "刚刚";
        }
        if (delta < 3_600_000L) {
            return (delta / 60_000L) + " 分钟前";
        }
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        LocalDate day = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate();
        LocalTime time = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalTime();
        if (day.equals(today)) {
            return "今天 " + CLOCK.format(time);
        }
        if (day.equals(today.minusDays(1))) {
            return "昨天 " + CLOCK.format(time);
        }
        if (day.getYear() == today.getYear()) {
            return day.getMonthValue() + "月" + day.getDayOfMonth() + "日 " + CLOCK.format(time);
        }
        return DATE.format(day);
    }
}
