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

import android.os.Handler;
import android.os.HandlerThread;
import android.os.OutcomeReceiver;
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestMode;
import android.scheduling.RebootWindow;
import android.util.AtomicFile;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class RebootRequestTrackerTest {

    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final long TIMEOUT_MS = 5000;

    private HandlerThread mHandlerThread;
    private RebootRequestTracker mTracker;
    private AtomicFile mStateFile;

    @Before
    public void setUp() throws Exception {
        mHandlerThread = new HandlerThread("RebootRequestTrackerTest");
        mHandlerThread.start();
        File tempFile = File.createTempFile("tracker_test", ".pb");
        tempFile.deleteOnExit();
        mStateFile = new AtomicFile(tempFile);
        mTracker =
                new RebootRequestTracker(
                        new RebootSchedulerDataStore(mStateFile),
                        new Handler(mHandlerThread.getLooper()));
    }

    @After
    public void tearDown() {
        if (mHandlerThread != null) {
            mHandlerThread.quitSafely();
        }
    }

    @Test
    public void getAllRebootRequests_returnsAllRequests() throws Exception {
        RebootRequest request1 = createImmediateRequest("com.pkg1");
        RebootRequest request2 = createWindowRequest("com.pkg2", 2000L, 0);
        addRequest(request1);
        addRequest(request2);

        List<RebootRequest> allRequests = mTracker.getAllRebootRequests();

        assertThat(allRequests).containsExactly(request1, request2);
    }

    @Test
    public void addRequest_succeeds() throws Exception {
        RebootRequest request1 = createImmediateRequest("com.pkg1");
        RebootRequest request2 = createWindowRequest("com.pkg2", 2000L, 0);

        addRequest(request1);
        addRequest(request2);

        assertThat(mTracker.getClientRequest(createClientId("com.pkg1"))).isEqualTo(request1);
        assertThat(mTracker.getClientRequest(createClientId("com.pkg2"))).isEqualTo(request2);
        assertThat(mTracker.getClientRequest(createClientId("com.pkg3"))).isNull();
    }

    @Test
    public void addRequest_overridesExisting() throws Exception {
        RebootRequest request1 = createImmediateRequest("com.pkg1");
        RebootRequest request2 = createWindowRequest("com.pkg1", 3000L, 0);

        addRequest(request1);
        addRequest(request2);

        assertThat(mTracker.getClientRequest(createClientId("com.pkg1"))).isEqualTo(request2);
    }

    @Test
    public void addRequest_invalidMechanism_callsOnError() {
        RebootRequest request = createImmediateRequest("com.pkg1");
        request.mechanism = 999;

        AtomicReference<Exception> errorRef = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        mTracker.addRequest(
                request,
                new OutcomeReceiver<Void, Exception>() {
                    @Override
                    public void onResult(Void result) {
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception e) {
                        errorRef.set(e);
                        latch.countDown();
                    }
                });

        try {
            assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        assertThat(errorRef.get()).isInstanceOf(IllegalArgumentException.class);
        assertThat(mTracker.getAllRebootRequests()).isEmpty();
    }

    @Test
    public void addRequest_invalidMode_callsOnError() {
        RebootRequest request = createImmediateRequest("com.pkg1");
        request.mode = 999;

        AtomicReference<Exception> errorRef = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        mTracker.addRequest(
                request,
                new OutcomeReceiver<Void, Exception>() {
                    @Override
                    public void onResult(Void result) {
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception e) {
                        errorRef.set(e);
                        latch.countDown();
                    }
                });

        try {
            assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        assertThat(errorRef.get()).isInstanceOf(IllegalArgumentException.class);
        assertThat(mTracker.getAllRebootRequests()).isEmpty();
    }

    @Test
    public void addRequest_invalidUrgency_callsOnError() {
        RebootRequest request = createImmediateRequest("com.pkg1");
        request.urgency = 999;

        AtomicReference<Exception> errorRef = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        mTracker.addRequest(
                request,
                new OutcomeReceiver<Void, Exception>() {
                    @Override
                    public void onResult(Void result) {
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception e) {
                        errorRef.set(e);
                        latch.countDown();
                    }
                });

        try {
            assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        assertThat(errorRef.get()).isInstanceOf(IllegalArgumentException.class);
        assertThat(mTracker.getAllRebootRequests()).isEmpty();
    }

    @Test
    public void removeRequest_succeeds() throws Exception {
        RebootRequest req1 = createImmediateRequest("com.pkg1");
        addRequest(req1);

        removeRequest(createClientId("com.pkg1"));

        assertThat(mTracker.getClientRequest(createClientId("com.pkg1"))).isNull();
    }

    @Test
    public void removeRequest_doesNotExist_doesNotCrash() throws Exception {
        removeRequest(createClientId("com.unknown"));
    }

    @Test
    public void findEarliestRebootWindowGroup_noRequests_returnsNull() {
        RebootWindow window = new RebootWindow(LocalTime.of(2, 0), LocalTime.of(4, 0));
        Instant minTime = Instant.ofEpochSecond(1000L);

        RebootWindowGroup group = mTracker.findEarliestRebootWindowGroup(window, UTC, minTime);

        assertThat(group).isNull();
    }

    @Test
    public void findEarliestRebootWindowGroup_onlyImmediateRequests_returnsNull() throws Exception {
        RebootWindow window = new RebootWindow(LocalTime.of(2, 0), LocalTime.of(4, 0));
        Instant minTime = Instant.ofEpochSecond(1000L);

        addRequest(createImmediateRequest("com.pkg1"));
        RebootWindowGroup group = mTracker.findEarliestRebootWindowGroup(window, UTC, minTime);

        assertThat(group).isNull();
    }

    @Test
    public void findEarliestRebootWindowGroup_withWindowRequests() throws Exception {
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

        addRequest(request1);
        addRequest(request2);
        addRequest(request3);
        RebootWindowGroup group = mTracker.findEarliestRebootWindowGroup(window, UTC, minTime);

        assertThat(group).isNotNull();
        assertThat(group.getRequests()).containsExactly(request1, request2);
        assertThat(group.getTimeInterval().getStartTime())
                .isEqualTo(Instant.parse("2026-04-14T14:00:00Z"));
        assertThat(group.getTimeInterval().getEndTime())
                .isEqualTo(Instant.parse("2026-04-14T16:00:00Z"));
    }

    @Test
    public void findEarliestRebootWindowGroup_minTimePushesWindow() throws Exception {
        RebootWindow window = new RebootWindow(LocalTime.of(14, 0), LocalTime.of(16, 0));
        Instant minTime = Instant.parse("2026-04-14T17:00:00Z");
        RebootRequest request1 =
                createWindowRequest(
                        "com.pkg1", Instant.parse("2026-04-14T11:00:00Z").getEpochSecond(), 0);

        addRequest(request1);
        RebootWindowGroup group = mTracker.findEarliestRebootWindowGroup(window, UTC, minTime);

        assertThat(group).isNotNull();
        assertThat(group.getRequests()).containsExactly(request1);
        assertThat(group.getTimeInterval().getStartTime())
                .isEqualTo(Instant.parse("2026-04-15T14:00:00Z"));
        assertThat(group.getTimeInterval().getEndTime())
                .isEqualTo(Instant.parse("2026-04-15T16:00:00Z"));
    }

    @Test
    public void findEarliestRebootWindowGroup_splitsGroups() throws Exception {
        RebootWindow window = new RebootWindow(LocalTime.of(14, 0), LocalTime.of(16, 0));
        Instant minTime = Instant.parse("2026-04-14T10:00:00Z");
        RebootRequest request1 =
                createWindowRequest(
                        "com.pkg1", Instant.parse("2026-04-14T11:00:00Z").getEpochSecond(), 0);
        RebootRequest request2 =
                createWindowRequest(
                        "com.pkg2", Instant.parse("2026-04-15T15:00:00Z").getEpochSecond(), 0);

        addRequest(request1);
        addRequest(request2);
        RebootWindowGroup group1 = mTracker.findEarliestRebootWindowGroup(window, UTC, minTime);

        assertThat(group1).isNotNull();
        assertThat(group1.getRequests()).containsExactly(request1);
        assertThat(group1.getTimeInterval().getStartTime())
                .isEqualTo(Instant.parse("2026-04-14T14:00:00Z"));

        removeRequest(request1.clientId);
        RebootWindowGroup group2 = mTracker.findEarliestRebootWindowGroup(window, UTC, minTime);

        assertThat(group2).isNotNull();
        assertThat(group2.getRequests()).containsExactly(request2);
        assertThat(group2.getTimeInterval().getStartTime())
                .isEqualTo(Instant.parse("2026-04-15T14:00:00Z"));
    }

    @Test
    public void loadRequests_hydratesImmediateAndWindowRequests() throws Exception {
        RebootRequest immediateReq = createImmediateRequest("com.pkg1");
        RebootRequest windowReq = createWindowRequest("com.pkg2", 5000L, 0);

        addRequest(immediateReq);
        addRequest(windowReq);

        RebootRequestTracker newTracker =
                new RebootRequestTracker(
                        new RebootSchedulerDataStore(mStateFile),
                        new Handler(mHandlerThread.getLooper()));
        loadRequests(newTracker);

        assertThat(newTracker.getAllRebootRequests()).containsExactly(immediateReq, windowReq);
        assertThat(newTracker.getClientRequest(immediateReq.clientId)).isEqualTo(immediateReq);
        assertThat(newTracker.getClientRequest(windowReq.clientId)).isEqualTo(windowReq);
    }

    @Test
    public void loadRequests_nonExistentFile_startsEmpty() throws Exception {
        File nonExistentFile =
                new File(mStateFile.getBaseFile().getParentFile(), "non_existent.pb");
        if (nonExistentFile.exists()) {
            nonExistentFile.delete();
        }

        RebootRequestTracker tracker =
                new RebootRequestTracker(
                        new RebootSchedulerDataStore(new AtomicFile(nonExistentFile)),
                        new Handler(mHandlerThread.getLooper()));
        loadRequests(tracker);

        assertThat(tracker.getAllRebootRequests()).isEmpty();
        assertThat(tracker.getClientRequest(createClientId("com.pkg1"))).isNull();
    }

    @Test
    public void loadRequests_corruptedFile_handlesGracefullyAndStartsEmpty() throws Exception {
        File corruptedFile = File.createTempFile("corrupted_state", ".pb");
        corruptedFile.deleteOnExit();
        try (FileOutputStream fos = new FileOutputStream(corruptedFile)) {
            fos.write(new byte[] {1, 2, 3, 4, 5});
        }

        RebootRequestTracker tracker =
                new RebootRequestTracker(
                        new RebootSchedulerDataStore(new AtomicFile(corruptedFile)),
                        new Handler(mHandlerThread.getLooper()));
        loadRequests(tracker);

        assertThat(tracker.getAllRebootRequests()).isEmpty();
    }

    @Test
    public void loadRequests_hydratedRequestsCanBeRemovedAndPersisted() throws Exception {
        RebootRequest req1 = createImmediateRequest("com.pkg1");
        RebootRequest req2 = createWindowRequest("com.pkg2", 5000L, 0);

        addRequest(req1);
        addRequest(req2);

        RebootRequestTracker secondTracker =
                new RebootRequestTracker(
                        new RebootSchedulerDataStore(mStateFile),
                        new Handler(mHandlerThread.getLooper()));
        loadRequests(secondTracker);
        assertThat(secondTracker.getAllRebootRequests()).hasSize(2);

        CountDownLatch latch = new CountDownLatch(1);
        secondTracker.removeRequest(
                req1.clientId,
                new OutcomeReceiver<Void, Exception>() {
                    @Override
                    public void onResult(Void result) {
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception e) {
                        latch.countDown();
                    }
                });
        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();

        RebootRequestTracker thirdTracker =
                new RebootRequestTracker(
                        new RebootSchedulerDataStore(mStateFile),
                        new Handler(mHandlerThread.getLooper()));
        loadRequests(thirdTracker);
        assertThat(thirdTracker.getAllRebootRequests()).containsExactly(req2);
        assertThat(thirdTracker.getClientRequest(req1.clientId)).isNull();
    }

    @Test
    public void clearRequests_clearsInMemoryAndTruncatesPersistedRequests() throws Exception {
        RebootRequest immediateReq = createImmediateRequest("com.pkg1");
        RebootRequest windowReq = createWindowRequest("com.pkg2", 5000L, 0);

        addRequest(immediateReq);
        addRequest(windowReq);

        RebootRequestTracker coldBootTracker =
                new RebootRequestTracker(
                        new RebootSchedulerDataStore(mStateFile),
                        new Handler(mHandlerThread.getLooper()));
        loadRequests(coldBootTracker);
        assertThat(coldBootTracker.getAllRebootRequests()).hasSize(2);

        clearRequests(coldBootTracker);

        assertThat(coldBootTracker.getAllRebootRequests()).isEmpty();
        assertThat(coldBootTracker.getClientRequest(immediateReq.clientId)).isNull();
        assertThat(coldBootTracker.getClientRequest(windowReq.clientId)).isNull();

        // Ensure state on disk was also truncated
        RebootRequestTracker postColdBootTracker =
                new RebootRequestTracker(
                        new RebootSchedulerDataStore(mStateFile),
                        new Handler(mHandlerThread.getLooper()));
        loadRequests(postColdBootTracker);
        assertThat(postColdBootTracker.getAllRebootRequests()).isEmpty();
    }

    private void loadRequests(RebootRequestTracker tracker) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Exception> errorRef = new AtomicReference<>();
        tracker.loadRequests(
                new OutcomeReceiver<Void, Exception>() {
                    @Override
                    public void onResult(Void result) {
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception e) {
                        errorRef.set(e);
                        latch.countDown();
                    }
                });
        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        if (errorRef.get() != null) {
            throw errorRef.get();
        }
    }

    private void clearRequests(RebootRequestTracker tracker) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Exception> errorRef = new AtomicReference<>();
        tracker.clearRequests(
                new OutcomeReceiver<Void, Exception>() {
                    @Override
                    public void onResult(Void result) {
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception e) {
                        errorRef.set(e);
                        latch.countDown();
                    }
                });
        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        if (errorRef.get() != null) {
            throw errorRef.get();
        }
    }

    private void addRequest(RebootRequest request) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Exception> errorRef = new AtomicReference<>();
        mTracker.addRequest(
                request,
                new OutcomeReceiver<Void, Exception>() {
                    @Override
                    public void onResult(Void result) {
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception e) {
                        errorRef.set(e);
                        latch.countDown();
                    }
                });
        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        if (errorRef.get() != null) {
            throw errorRef.get();
        }
    }

    private void removeRequest(RebootClientId clientId) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Exception> errorRef = new AtomicReference<>();
        mTracker.removeRequest(
                clientId,
                new OutcomeReceiver<Void, Exception>() {
                    @Override
                    public void onResult(Void result) {
                        latch.countDown();
                    }

                    @Override
                    public void onError(Exception e) {
                        errorRef.set(e);
                        latch.countDown();
                    }
                });
        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        if (errorRef.get() != null) {
            throw errorRef.get();
        }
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
