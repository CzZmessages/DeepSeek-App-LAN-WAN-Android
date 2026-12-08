package com.czz.dsh_app.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneId;

public class RelativeTimeTest {

    private static long at(int year, int month, int day, int hour, int minute) {
        return LocalDate.of(year, month, day)
                .atTime(hour, minute)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli();
    }

    @Test
    public void zeroMeansUnknown() {
        assertEquals("", RelativeTime.format(0L, at(2026, 12, 8, 12, 0)));
    }

    @Test
    public void underOneMinuteIsJustNow() {
        long now = at(2026, 12, 8, 12, 0);
        assertEquals("刚刚", RelativeTime.format(now - 30_000L, now));
    }

    @Test
    public void underOneHourIsMinutes() {
        long now = at(2026, 12, 8, 12, 0);
        assertEquals("5 分钟前", RelativeTime.format(now - 5 * 60_000L, now));
    }

    @Test
    public void earlierTodayShowsClock() {
        long now = at(2026, 12, 8, 12, 0);
        assertEquals("今天 09:15", RelativeTime.format(at(2026, 12, 8, 9, 15), now));
    }

    @Test
    public void yesterdayShowsYesterday() {
        long now = at(2026, 12, 8, 12, 0);
        assertEquals("昨天 23:30", RelativeTime.format(at(2026, 12, 7, 23, 30), now));
    }

    @Test
    public void earlierThisYearShowsMonthDay() {
        long now = at(2026, 12, 8, 12, 0);
        assertEquals("11月2日 08:00", RelativeTime.format(at(2026, 11, 2, 8, 0), now));
    }

    @Test
    public void previousYearsShowDate() {
        long now = at(2026, 12, 8, 12, 0);
        assertEquals("2025-11-02", RelativeTime.format(at(2025, 11, 2, 8, 0), now));
    }
}
