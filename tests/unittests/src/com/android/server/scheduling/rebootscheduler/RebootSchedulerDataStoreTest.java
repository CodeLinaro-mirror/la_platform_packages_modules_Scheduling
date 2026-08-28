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
import android.util.AtomicFile;

import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.List;

/** Unit tests for {@link RebootSchedulerDataStore}. */
@SmallTest
public class RebootSchedulerDataStoreTest {

    private File mTempFile;
    private AtomicFile mStateFile;
    private RebootSchedulerDataStore mDataStore;

    @Before
    public void setUp() throws Exception {
        mTempFile = File.createTempFile("datastore_test", ".pb");
        mTempFile.deleteOnExit();
        mStateFile = new AtomicFile(mTempFile);
        mDataStore = new RebootSchedulerDataStore(mStateFile);
    }

    @After
    public void tearDown() {
        if (mTempFile != null && mTempFile.exists()) {
            mTempFile.delete();
        }
    }

    @Test
    public void readRebootRequestsSync_nonExistentFile_returnsEmptyList() throws Exception {
        if (mTempFile.exists()) {
            mTempFile.delete();
        }

        List<RebootRequest> requests = mDataStore.readRebootRequestsSync();

        assertThat(requests).isEmpty();
    }

    @Test
    public void readRebootRequestsSync_corruptedFile_returnsEmptyList() throws Exception {
        try (FileOutputStream fos = new FileOutputStream(mTempFile)) {
            fos.write(new byte[] {1, 2, 3, 4, 5});
        }

        List<RebootRequest> requests = mDataStore.readRebootRequestsSync();

        assertThat(requests).isEmpty();
    }

    @Test
    public void updateRebootRequestsSync_and_readRebootRequestsSync_persistsAndLoadsRequests()
            throws Exception {
        RebootRequest immediateRequest = createImmediateRequest("com.pkg.imm");
        RebootRequest windowRequest = createWindowRequest("com.pkg.window", 2000L, 0);

        mDataStore.updateRebootRequestsSync(List.of(immediateRequest, windowRequest));
        List<RebootRequest> requests = mDataStore.readRebootRequestsSync();

        assertThat(requests).containsExactly(immediateRequest, windowRequest);
    }

    @Test
    public void updateRebootRequestsSync_overwritesExistingRequests() throws Exception {
        RebootRequest request1 = createImmediateRequest("com.pkg1");
        mDataStore.updateRebootRequestsSync(List.of(request1));

        RebootRequest request2 = createImmediateRequest("com.pkg2");
        mDataStore.updateRebootRequestsSync(List.of(request2));

        List<RebootRequest> requests = mDataStore.readRebootRequestsSync();
        assertThat(requests).containsExactly(request2);
    }

    @Test
    public void updateRebootRequestsSync_createsParentDirectoriesIfNeeded() throws Exception {
        File parentDir =
                new File(mTempFile.getParentFile(), "nested_test_dir_" + System.nanoTime());
        File nestedFile = new File(parentDir, "nested_state.pb");
        parentDir.deleteOnExit();
        nestedFile.deleteOnExit();

        AtomicFile nestedAtomicFile = new AtomicFile(nestedFile);
        RebootSchedulerDataStore nestedDataStore = new RebootSchedulerDataStore(nestedAtomicFile);

        RebootRequest request = createImmediateRequest("com.pkg.nested");
        nestedDataStore.updateRebootRequestsSync(List.of(request));

        assertThat(nestedFile.exists()).isTrue();
        List<RebootRequest> loaded = nestedDataStore.readRebootRequestsSync();
        assertThat(loaded).containsExactly(request);

        nestedAtomicFile.delete();
        parentDir.delete();
    }

    @Test
    public void clearRebootRequestsSync_clearsRequestsAndPreservesUnifiedRebootWindow()
            throws Exception {
        LocalTimeProto startTime = LocalTimeProto.newBuilder().setHour(2).setMinute(0).build();
        LocalTimeProto endTime = LocalTimeProto.newBuilder().setHour(4).setMinute(0).build();
        RebootWindowProto windowProto =
                RebootWindowProto.newBuilder().setStartTime(startTime).setEndTime(endTime).build();
        RebootRequest request = createImmediateRequest("com.pkg1");
        RebootSchedulerStateProto initialState =
                RebootSchedulerStateProto.newBuilder()
                        .setUnifiedRebootWindow(windowProto)
                        .addRequests(RebootSchedulerProtoUtils.toRebootRequestProto(request))
                        .build();

        try (FileOutputStream fos = new FileOutputStream(mTempFile)) {
            initialState.writeTo(fos);
        }

        RebootSchedulerDataStore dataStore = new RebootSchedulerDataStore(mStateFile);

        dataStore.clearRebootRequestsSync();

        List<RebootRequest> requests = dataStore.readRebootRequestsSync();
        assertThat(requests).isEmpty();

        try (FileInputStream fis = mStateFile.openRead()) {
            RebootSchedulerStateProto diskState = RebootSchedulerStateProto.parseFrom(fis);
            assertThat(diskState.hasUnifiedRebootWindow()).isTrue();
            assertThat(diskState.getUnifiedRebootWindow()).isEqualTo(windowProto);
            assertThat(diskState.getRequestsCount()).isEqualTo(0);
        }
    }

    @Test
    public void readRebootRequestsSync_cachesStateInMemory() throws Exception {
        RebootRequest request = createImmediateRequest("com.pkg.cached");
        mDataStore.updateRebootRequestsSync(List.of(request));

        List<RebootRequest> firstRead = mDataStore.readRebootRequestsSync();
        assertThat(firstRead).containsExactly(request);

        // Delete backing file to verify subsequent read returns cached state without hitting disk
        mTempFile.delete();
        assertThat(mTempFile.exists()).isFalse();

        List<RebootRequest> cachedRead = mDataStore.readRebootRequestsSync();
        assertThat(cachedRead).containsExactly(request);
    }

    @Test
    public void updateRebootRequestsSync_updatesInMemoryCache() throws Exception {
        RebootRequest request1 = createImmediateRequest("com.pkg1");
        mDataStore.updateRebootRequestsSync(List.of(request1));

        RebootRequest request2 = createImmediateRequest("com.pkg2");
        mDataStore.updateRebootRequestsSync(List.of(request2));

        // Delete backing file to verify cache has the updated request2
        mTempFile.delete();
        assertThat(mTempFile.exists()).isFalse();

        List<RebootRequest> read = mDataStore.readRebootRequestsSync();
        assertThat(read).containsExactly(request2);
    }

    @Test
    public void clearRebootRequestsSync_updatesInMemoryCache() throws Exception {
        RebootRequest request = createImmediateRequest("com.pkg1");
        mDataStore.updateRebootRequestsSync(List.of(request));

        mDataStore.clearRebootRequestsSync();

        // Delete backing file to verify cache has been cleared
        mTempFile.delete();
        assertThat(mTempFile.exists()).isFalse();

        List<RebootRequest> read = mDataStore.readRebootRequestsSync();
        assertThat(read).isEmpty();
    }

    @Test
    public void updateRebootRequestsSync_preservesUnifiedRebootWindow() throws Exception {
        LocalTimeProto startTime = LocalTimeProto.newBuilder().setHour(1).setMinute(30).build();
        LocalTimeProto endTime = LocalTimeProto.newBuilder().setHour(3).setMinute(30).build();
        RebootWindowProto windowProto =
                RebootWindowProto.newBuilder().setStartTime(startTime).setEndTime(endTime).build();
        RebootSchedulerStateProto initialState =
                RebootSchedulerStateProto.newBuilder().setUnifiedRebootWindow(windowProto).build();

        try (FileOutputStream fos = new FileOutputStream(mTempFile)) {
            initialState.writeTo(fos);
        }

        RebootSchedulerDataStore dataStore = new RebootSchedulerDataStore(mStateFile);
        RebootRequest request = createImmediateRequest("com.pkg.update");

        dataStore.updateRebootRequestsSync(List.of(request));

        try (FileInputStream fis = mStateFile.openRead()) {
            RebootSchedulerStateProto diskState = RebootSchedulerStateProto.parseFrom(fis);
            assertThat(diskState.hasUnifiedRebootWindow()).isTrue();
            assertThat(diskState.getUnifiedRebootWindow()).isEqualTo(windowProto);
            assertThat(diskState.getRequestsCount()).isEqualTo(1);
        }
    }

    @Test
    public void readUnifiedRebootWindowSync_noWindowConfigured_returnsNull() throws Exception {
        RebootWindow window = mDataStore.readUnifiedRebootWindowSync();

        assertThat(window).isNull();
    }

    @Test
    public void updateUnifiedRebootWindowSync_persistsAndRestoresWindow() throws Exception {
        RebootWindow customWindow =
                new RebootWindow(java.time.LocalTime.of(1, 15), java.time.LocalTime.of(3, 45));

        mDataStore.updateUnifiedRebootWindowSync(customWindow);

        RebootWindow restored = mDataStore.readUnifiedRebootWindowSync();
        assertThat(restored).isNotNull();
        assertThat(restored.getStartTime()).isEqualTo(customWindow.getStartTime());
        assertThat(restored.getEndTime()).isEqualTo(customWindow.getEndTime());
    }

    @Test
    public void updateUnifiedRebootWindowSync_preservesExistingRequests() throws Exception {
        RebootRequest request = createImmediateRequest("com.pkg.req");
        mDataStore.updateRebootRequestsSync(List.of(request));
        RebootWindow customWindow =
                new RebootWindow(java.time.LocalTime.of(4, 0), java.time.LocalTime.of(6, 0));

        mDataStore.updateUnifiedRebootWindowSync(customWindow);

        List<RebootRequest> requests = mDataStore.readRebootRequestsSync();
        RebootWindow window = mDataStore.readUnifiedRebootWindowSync();
        assertThat(requests).containsExactly(request);
        assertThat(window).isNotNull();
        assertThat(window.getStartTime()).isEqualTo(customWindow.getStartTime());
        assertThat(window.getEndTime()).isEqualTo(customWindow.getEndTime());
    }

    @Test
    public void readUnifiedRebootWindowSync_corruptedWindow_returnsNullGracefully()
            throws Exception {
        LocalTimeProto invalidStartTime =
                LocalTimeProto.newBuilder().setHour(99).setMinute(0).build();
        LocalTimeProto validEndTime = LocalTimeProto.newBuilder().setHour(4).setMinute(0).build();
        RebootWindowProto corruptedWindowProto =
                RebootWindowProto.newBuilder()
                        .setStartTime(invalidStartTime)
                        .setEndTime(validEndTime)
                        .build();
        RebootSchedulerStateProto initialState =
                RebootSchedulerStateProto.newBuilder()
                        .setUnifiedRebootWindow(corruptedWindowProto)
                        .build();

        try (FileOutputStream fos = new FileOutputStream(mTempFile)) {
            initialState.writeTo(fos);
        }

        RebootSchedulerDataStore dataStore = new RebootSchedulerDataStore(mStateFile);

        RebootWindow restored = dataStore.readUnifiedRebootWindowSync();

        assertThat(restored).isNull();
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
