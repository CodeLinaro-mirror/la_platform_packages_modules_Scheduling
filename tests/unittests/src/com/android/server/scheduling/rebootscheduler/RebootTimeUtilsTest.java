/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.server.scheduling.rebootscheduler;

import static com.google.common.truth.Truth.assertThat;

import android.scheduling.RebootRequest;

import com.android.server.scheduling.rebootscheduler.RebootWindow;
import com.android.server.scheduling.rebootscheduler.RebootWindowGroup.UtcTimeInterval;

import org.junit.Test;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

public class RebootTimeUtilsTest {

    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final ZoneId PST = ZoneId.of("America/Los_Angeles");

    @Test
    public void computeRebootInterval_windowSameDay_minimumBeforeWindow() {
        Instant minimum = Instant.parse("2026-04-14T10:00:00Z");
        RebootWindow window = new RebootWindow(LocalTime.of(14, 0), LocalTime.of(16, 0));

        UtcTimeInterval interval =
                RebootTimeUtils.computeRebootInterval(minimum.getEpochSecond(), window, UTC);

        assertThat(interval.getStartTime()).isEqualTo(Instant.parse("2026-04-14T14:00:00Z"));
        assertThat(interval.getEndTime()).isEqualTo(Instant.parse("2026-04-14T16:00:00Z"));
    }

    @Test
    public void computeRebootInterval_windowSameDay_minimumDuringWindow() {
        Instant minimum = Instant.parse("2026-04-14T15:00:00Z");
        RebootWindow window = new RebootWindow(LocalTime.of(14, 0), LocalTime.of(16, 0));

        UtcTimeInterval interval =
                RebootTimeUtils.computeRebootInterval(minimum.getEpochSecond(), window, UTC);

        assertThat(interval.getStartTime()).isEqualTo(Instant.parse("2026-04-14T14:00:00Z"));
        assertThat(interval.getEndTime()).isEqualTo(Instant.parse("2026-04-14T16:00:00Z"));
    }

    @Test
    public void computeRebootInterval_windowSameDay_minimumAtWindowEnd() {
        Instant minimum = Instant.parse("2026-04-14T16:00:00Z");
        RebootWindow window = new RebootWindow(LocalTime.of(14, 0), LocalTime.of(16, 0));

        UtcTimeInterval interval =
                RebootTimeUtils.computeRebootInterval(minimum.getEpochSecond(), window, UTC);

        assertThat(interval.getStartTime()).isEqualTo(Instant.parse("2026-04-15T14:00:00Z"));
        assertThat(interval.getEndTime()).isEqualTo(Instant.parse("2026-04-15T16:00:00Z"));
    }

    @Test
    public void computeRebootInterval_windowSameDay_minimumAfterWindow() {
        Instant minimum = Instant.parse("2026-04-14T18:00:00Z");
        RebootWindow window = new RebootWindow(LocalTime.of(14, 0), LocalTime.of(16, 0));

        UtcTimeInterval interval =
                RebootTimeUtils.computeRebootInterval(minimum.getEpochSecond(), window, UTC);

        assertThat(interval.getStartTime()).isEqualTo(Instant.parse("2026-04-15T14:00:00Z"));
        assertThat(interval.getEndTime()).isEqualTo(Instant.parse("2026-04-15T16:00:00Z"));
    }

    @Test
    public void computeRebootInterval_windowSpansMidnight_minimumBeforeWindow() {
        Instant minimum = Instant.parse("2026-04-14T10:00:00Z");
        RebootWindow window = new RebootWindow(LocalTime.of(22, 0), LocalTime.of(2, 0));

        UtcTimeInterval interval =
                RebootTimeUtils.computeRebootInterval(minimum.getEpochSecond(), window, UTC);

        assertThat(interval.getStartTime()).isEqualTo(Instant.parse("2026-04-14T22:00:00Z"));
        assertThat(interval.getEndTime()).isEqualTo(Instant.parse("2026-04-15T02:00:00Z"));
    }

    @Test
    public void computeRebootInterval_windowSpansMidnight_minimumAfterWindowEnds() {
        Instant minimum = Instant.parse("2026-04-14T05:00:00Z");
        RebootWindow window = new RebootWindow(LocalTime.of(22, 0), LocalTime.of(2, 0));

        UtcTimeInterval interval =
                RebootTimeUtils.computeRebootInterval(minimum.getEpochSecond(), window, UTC);

        assertThat(interval.getStartTime()).isEqualTo(Instant.parse("2026-04-14T22:00:00Z"));
        assertThat(interval.getEndTime()).isEqualTo(Instant.parse("2026-04-15T02:00:00Z"));
    }

    @Test
    public void computeRebootInterval_withDifferentTimeZone() {
        ZonedDateTime minDateTime = ZonedDateTime.of(2026, 4, 14, 10, 0, 0, 0, PST);
        Instant minimum = minDateTime.toInstant();
        RebootWindow window = new RebootWindow(LocalTime.of(14, 0), LocalTime.of(16, 0));
        ZonedDateTime expectedStart = ZonedDateTime.of(2026, 4, 14, 14, 0, 0, 0, PST);
        ZonedDateTime expectedEnd = ZonedDateTime.of(2026, 4, 14, 16, 0, 0, 0, PST);

        UtcTimeInterval interval =
                RebootTimeUtils.computeRebootInterval(minimum.getEpochSecond(), window, PST);

        assertThat(interval.getStartTime()).isEqualTo(expectedStart.toInstant());
        assertThat(interval.getEndTime()).isEqualTo(expectedEnd.toInstant());
    }

    @Test
    public void isTimeInRebootWindow_windowSameDay() {
        RebootWindow window = new RebootWindow(LocalTime.of(10, 0), LocalTime.of(14, 0));

        assertThat(RebootTimeUtils.isTimeInRebootWindow(LocalTime.of(9, 59), window)).isFalse();
        assertThat(RebootTimeUtils.isTimeInRebootWindow(LocalTime.of(10, 0), window)).isTrue();
        assertThat(RebootTimeUtils.isTimeInRebootWindow(LocalTime.of(12, 0), window)).isTrue();
        assertThat(RebootTimeUtils.isTimeInRebootWindow(LocalTime.of(14, 0), window)).isTrue();
        assertThat(RebootTimeUtils.isTimeInRebootWindow(LocalTime.of(14, 1), window)).isFalse();
    }

    @Test
    public void isTimeInRebootWindow_windowSpansMidnight() {
        RebootWindow window = new RebootWindow(LocalTime.of(22, 0), LocalTime.of(2, 0));

        assertThat(RebootTimeUtils.isTimeInRebootWindow(LocalTime.of(21, 59), window)).isFalse();
        assertThat(RebootTimeUtils.isTimeInRebootWindow(LocalTime.of(22, 0), window)).isTrue();
        assertThat(RebootTimeUtils.isTimeInRebootWindow(LocalTime.of(23, 0), window)).isTrue();
        assertThat(RebootTimeUtils.isTimeInRebootWindow(LocalTime.of(0, 0), window)).isTrue();
        assertThat(RebootTimeUtils.isTimeInRebootWindow(LocalTime.of(1, 0), window)).isTrue();
        assertThat(RebootTimeUtils.isTimeInRebootWindow(LocalTime.of(2, 0), window)).isTrue();
        assertThat(RebootTimeUtils.isTimeInRebootWindow(LocalTime.of(2, 1), window)).isFalse();
    }

    @Test
    public void computeMinTimestampSeconds() {
        RebootRequest request = new RebootRequest();
        request.timestampSeconds = 1600000000L;
        request.delaySeconds = 3600L;

        assertThat(RebootTimeUtils.computeMinTimestampSeconds(request)).isEqualTo(1600003600L);
    }
}
