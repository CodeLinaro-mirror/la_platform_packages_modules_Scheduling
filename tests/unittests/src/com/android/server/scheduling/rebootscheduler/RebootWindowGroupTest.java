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

import org.junit.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class RebootWindowGroupTest {

    @Test
    public void testUtcTimeInterval_constructorWithSeconds() {
        long startSeconds = 1600000000L;
        long endSeconds = 1600000100L;
        RebootWindowGroup.UtcTimeInterval interval =
                new RebootWindowGroup.UtcTimeInterval(startSeconds, endSeconds);

        assertThat(interval.getStartTime()).isEqualTo(Instant.ofEpochSecond(startSeconds));
        assertThat(interval.getEndTime()).isEqualTo(Instant.ofEpochSecond(endSeconds));
    }

    @Test
    public void testUtcTimeInterval_constructorWithInstants() {
        Instant start = Instant.ofEpochSecond(1600000000L);
        Instant end = Instant.ofEpochSecond(1600000100L);
        RebootWindowGroup.UtcTimeInterval interval =
                new RebootWindowGroup.UtcTimeInterval(start, end);

        assertThat(interval.getStartTime()).isEqualTo(start);
        assertThat(interval.getEndTime()).isEqualTo(end);
    }

    @Test
    public void testUtcTimeInterval_startsBefore() {
        RebootWindowGroup.UtcTimeInterval interval1 =
                new RebootWindowGroup.UtcTimeInterval(100, 200);
        RebootWindowGroup.UtcTimeInterval interval2 =
                new RebootWindowGroup.UtcTimeInterval(150, 250);

        assertThat(interval1.startsBefore(interval2)).isTrue();
        assertThat(interval2.startsBefore(interval1)).isFalse();
    }

    @Test
    public void testUtcTimeInterval_startsAfter() {
        RebootWindowGroup.UtcTimeInterval interval1 =
                new RebootWindowGroup.UtcTimeInterval(100, 200);
        RebootWindowGroup.UtcTimeInterval interval2 =
                new RebootWindowGroup.UtcTimeInterval(150, 250);

        assertThat(interval2.startsAfter(interval1)).isTrue();
        assertThat(interval1.startsAfter(interval2)).isFalse();
    }

    @Test
    public void testUtcTimeInterval_equalsAndHashCode() {
        RebootWindowGroup.UtcTimeInterval interval1 =
                new RebootWindowGroup.UtcTimeInterval(100, 200);
        RebootWindowGroup.UtcTimeInterval interval2 =
                new RebootWindowGroup.UtcTimeInterval(150, 250);
        RebootWindowGroup.UtcTimeInterval interval3 =
                new RebootWindowGroup.UtcTimeInterval(100, 200);

        assertThat(interval1.equals(interval3)).isTrue();
        assertThat(interval1.hashCode()).isEqualTo(interval3.hashCode());
        assertThat(interval1.equals(interval2)).isFalse();
        assertThat(interval1.equals(null)).isFalse();
        assertThat(interval1.equals(new Object())).isFalse();
    }

    @Test
    public void testRebootWindowGroup_getters() {
        RebootWindowGroup.UtcTimeInterval interval =
                new RebootWindowGroup.UtcTimeInterval(100, 200);
        List<RebootRequest> requests = new ArrayList<>();
        RebootRequest request = new RebootRequest();
        requests.add(request);

        RebootWindowGroup group = new RebootWindowGroup(interval, requests);

        assertThat(group.getTimeInterval()).isEqualTo(interval);
        assertThat(group.getRequests()).isEqualTo(requests);
    }
}
