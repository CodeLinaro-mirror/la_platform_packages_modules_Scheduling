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

import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestMode;
import android.scheduling.RebootWindow;

import org.junit.Before;
import org.junit.Test;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

public class RebootRequestTrackerTest {

    private static final ZoneId UTC = ZoneId.of("UTC");

    private RebootRequestTracker mTracker;

    @Before
    public void setUp() {
        mTracker = new RebootRequestTracker();
    }

    @Test
    public void getAllRebootRequests_returnsAllRequests() {
        RebootRequest request1 = createImmediateRequest("com.pkg1");
        RebootRequest request2 = createWindowRequest("com.pkg2", 2000L, 0);
        mTracker.addRequest(request1);
        mTracker.addRequest(request2);

        List<RebootRequest> allRequests = mTracker.getAllRebootRequests();

        assertThat(allRequests).containsExactly(request1, request2);
    }

    @Test
    public void addRequest_succeeds() {
        RebootRequest request1 = createImmediateRequest("com.pkg1");
        RebootRequest request2 = createWindowRequest("com.pkg2", 2000L, 0);

        mTracker.addRequest(request1);
        mTracker.addRequest(request2);

        assertThat(mTracker.getClientRequest(createClientId("com.pkg1"))).isEqualTo(request1);
        assertThat(mTracker.getClientRequest(createClientId("com.pkg2"))).isEqualTo(request2);
        assertThat(mTracker.getClientRequest(createClientId("com.pkg3"))).isNull();
    }

    @Test
    public void addRequest_overridesExisting() {
        RebootRequest request1 = createImmediateRequest("com.pkg1");
        RebootRequest request2 = createWindowRequest("com.pkg1", 3000L, 0);

        mTracker.addRequest(request1);
        mTracker.addRequest(request2);

        assertThat(mTracker.getClientRequest(createClientId("com.pkg1"))).isEqualTo(request2);
    }

    @Test
    public void removeRequest_succeeds() {
        RebootRequest req1 = createImmediateRequest("com.pkg1");
        mTracker.addRequest(req1);

        mTracker.removeRequest(createClientId("com.pkg1"));

        assertThat(mTracker.getClientRequest(createClientId("com.pkg1"))).isNull();
    }

    @Test
    public void removeRequest_doesNotExist_doesNotCrash() {
        mTracker.removeRequest(createClientId("com.unknown"));
    }

    @Test
    public void findEarliestRebootWindowGroup_noRequests_returnsNull() {
        RebootWindow window = new RebootWindow(LocalTime.of(2, 0), LocalTime.of(4, 0));
        Instant minTime = Instant.ofEpochSecond(1000L);

        RebootWindowGroup group = mTracker.findEarliestRebootWindowGroup(window, UTC, minTime);

        assertThat(group).isNull();
    }

    @Test
    public void findEarliestRebootWindowGroup_onlyImmediateRequests_returnsNull() {
        RebootWindow window = new RebootWindow(LocalTime.of(2, 0), LocalTime.of(4, 0));
        Instant minTime = Instant.ofEpochSecond(1000L);

        mTracker.addRequest(createImmediateRequest("com.pkg1"));
        RebootWindowGroup group = mTracker.findEarliestRebootWindowGroup(window, UTC, minTime);

        assertThat(group).isNull();
    }

    @Test
    public void findEarliestRebootWindowGroup_withWindowRequests() {
        RebootWindow window = new RebootWindow(LocalTime.of(14, 0), LocalTime.of(16, 0));
        Instant minTime = Instant.parse("2026-04-14T10:00:00Z");
        RebootRequest request1 =
                createWindowRequest(
                        "com.pkg1", Instant.parse("2026-04-14T11:00:00Z").getEpochSecond(), 0);
        RebootRequest request2 =
                createWindowRequest(
                        "com.pkg2", Instant.parse("2026-04-14T15:00:00Z").getEpochSecond(), 0);
        RebootRequest request3 =
                createWindowRequest(
                        "com.pkg3", Instant.parse("2026-04-15T11:00:00Z").getEpochSecond(), 0);

        mTracker.addRequest(request1);
        mTracker.addRequest(request2);
        mTracker.addRequest(request3);
        RebootWindowGroup group = mTracker.findEarliestRebootWindowGroup(window, UTC, minTime);

        assertThat(group).isNotNull();
        assertThat(group.getRequests()).containsExactly(request1, request2);
        assertThat(group.getTimeInterval().getStartTime())
                .isEqualTo(Instant.parse("2026-04-14T14:00:00Z"));
        assertThat(group.getTimeInterval().getEndTime())
                .isEqualTo(Instant.parse("2026-04-14T16:00:00Z"));
    }

    @Test
    public void findEarliestRebootWindowGroup_minTimePushesWindow() {
        RebootWindow window = new RebootWindow(LocalTime.of(14, 0), LocalTime.of(16, 0));
        Instant minTime = Instant.parse("2026-04-14T17:00:00Z");
        RebootRequest request1 =
                createWindowRequest(
                        "com.pkg1", Instant.parse("2026-04-14T11:00:00Z").getEpochSecond(), 0);

        mTracker.addRequest(request1);
        RebootWindowGroup group = mTracker.findEarliestRebootWindowGroup(window, UTC, minTime);

        assertThat(group).isNotNull();
        assertThat(group.getRequests()).containsExactly(request1);
        assertThat(group.getTimeInterval().getStartTime())
                .isEqualTo(Instant.parse("2026-04-15T14:00:00Z"));
        assertThat(group.getTimeInterval().getEndTime())
                .isEqualTo(Instant.parse("2026-04-15T16:00:00Z"));
    }

    @Test
    public void findEarliestRebootWindowGroup_splitsGroups() {
        RebootWindow window = new RebootWindow(LocalTime.of(14, 0), LocalTime.of(16, 0));
        Instant minTime = Instant.parse("2026-04-14T10:00:00Z");
        RebootRequest request1 =
                createWindowRequest(
                        "com.pkg1", Instant.parse("2026-04-14T11:00:00Z").getEpochSecond(), 0);
        RebootRequest request2 =
                createWindowRequest(
                        "com.pkg2", Instant.parse("2026-04-15T15:00:00Z").getEpochSecond(), 0);

        mTracker.addRequest(request1);
        mTracker.addRequest(request2);
        RebootWindowGroup group1 = mTracker.findEarliestRebootWindowGroup(window, UTC, minTime);

        assertThat(group1).isNotNull();
        assertThat(group1.getRequests()).containsExactly(request1);
        assertThat(group1.getTimeInterval().getStartTime())
                .isEqualTo(Instant.parse("2026-04-14T14:00:00Z"));

        mTracker.removeRequest(request1.clientId);
        RebootWindowGroup group2 = mTracker.findEarliestRebootWindowGroup(window, UTC, minTime);

        assertThat(group2).isNotNull();
        assertThat(group2.getRequests()).containsExactly(request2);
        assertThat(group2.getTimeInterval().getStartTime())
                .isEqualTo(Instant.parse("2026-04-15T14:00:00Z"));
    }

    private static RebootClientId createClientId(String packageName) {
        RebootClientId id = new RebootClientId();
        id.packageName = packageName;
        return id;
    }

    private static RebootRequest createImmediateRequest(String packageName) {
        RebootRequest req = new RebootRequest();
        req.clientId = createClientId(packageName);
        req.mode = RebootRequestMode.IMMEDIATE_WHEN_READY;
        req.timestampSeconds = 1000L;
        req.delaySeconds = 0;
        return req;
    }

    private static RebootRequest createWindowRequest(
            String packageName, long timestampUtc, long delaySeconds) {
        RebootRequest req = new RebootRequest();
        req.clientId = createClientId(packageName);
        req.mode = RebootRequestMode.WITHIN_WINDOW;
        req.timestampSeconds = timestampUtc;
        req.delaySeconds = delaySeconds;
        return req;
    }
}
