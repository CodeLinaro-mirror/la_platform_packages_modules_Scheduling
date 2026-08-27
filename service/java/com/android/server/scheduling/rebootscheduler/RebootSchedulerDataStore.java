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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresFlag;
import android.annotation.WorkerThread;
import android.content.ApexEnvironment;
import android.scheduling.RebootRequest;
import android.scheduling.RebootWindow;
import android.util.AtomicFile;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.scheduling.flags.Flags;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Handles flash memory persistence of reboot scheduler state using {@link AtomicFile}. */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
class RebootSchedulerDataStore {
    private static final String TAG = "RebootScheduler";
    private static final String STATE_FILE_NAME = "reboot_scheduler_state.pb";

    private final Object mLock = new Object();
    @NonNull private final AtomicFile mStateAtomicFile;

    @GuardedBy("mLock")
    @Nullable
    private RebootSchedulerStateProto mCachedState;

    public RebootSchedulerDataStore() {
        this(
                new AtomicFile(
                        new File(
                                ApexEnvironment.getApexEnvironment("com.android.scheduling")
                                        .getDeviceProtectedDataDir(),
                                STATE_FILE_NAME)));
    }

    @VisibleForTesting
    public RebootSchedulerDataStore(@NonNull AtomicFile stateAtomicFile) {
        mStateAtomicFile = stateAtomicFile;
    }

    /**
     * Synchronously reads persisted reboot requests from cache or disk and converts them to domain
     * objects.
     *
     * @return a list containing all persisted reboot requests.
     * @throws IOException if reading from disk fails
     */
    @WorkerThread
    @NonNull
    public List<RebootRequest> readRebootRequestsSync() throws IOException {
        RebootSchedulerStateProto state = readState();
        List<RebootRequest> requests = new ArrayList<>();
        for (RebootRequestProto proto : state.getRequestsList()) {
            try {
                requests.add(RebootSchedulerProtoUtils.toRebootRequest(proto));
            } catch (IllegalArgumentException e) {
                Log.e(TAG, "Failed to parse reboot request from state file", e);
            }
        }
        return requests;
    }

    /**
     * Synchronously updates the reboot requests in persistent storage and memory cache.
     *
     * @param requests list of reboot requests to persist
     * @throws IOException if writing to disk fails
     */
    @WorkerThread
    public void updateRebootRequestsSync(@NonNull List<RebootRequest> requests) throws IOException {
        RebootSchedulerStateProto currentState = readState();
        RebootSchedulerStateProto.Builder stateBuilder = RebootSchedulerStateProto.newBuilder();
        if (currentState.hasUnifiedRebootWindow()) {
            stateBuilder.setUnifiedRebootWindow(currentState.getUnifiedRebootWindow());
        }
        for (RebootRequest request : requests) {
            stateBuilder.addRequests(RebootSchedulerProtoUtils.toRebootRequestProto(request));
        }
        writeState(stateBuilder.build());
    }

    /**
     * Synchronously clears all reboot requests from persistent storage and memory cache while
     * preserving the configured unified reboot window.
     *
     * @throws IOException if writing to disk fails
     */
    @WorkerThread
    public void clearRebootRequestsSync() throws IOException {
        RebootSchedulerStateProto currentState = readState();
        RebootSchedulerStateProto.Builder stateBuilder = RebootSchedulerStateProto.newBuilder();
        if (currentState.hasUnifiedRebootWindow()) {
            stateBuilder.setUnifiedRebootWindow(currentState.getUnifiedRebootWindow());
        }
        writeState(stateBuilder.build());
    }

    /**
     * Synchronously reads the persisted unified reboot window from cache or disk and converts it to
     * a domain {@link RebootWindow}.
     *
     * @return the persisted {@link RebootWindow}, or {@code null} if not configured or on failure.
     */
    @WorkerThread
    @Nullable
    public RebootWindow readUnifiedRebootWindowSync() {
        RebootSchedulerStateProto state = readState();
        if (!state.hasUnifiedRebootWindow()) {
            return null;
        }
        try {
            return RebootSchedulerProtoUtils.toRebootWindow(state.getUnifiedRebootWindow());
        } catch (IllegalArgumentException e) {
            Log.e(TAG, "Failed to parse unified reboot window from state file", e);
            return null;
        }
    }

    /**
     * Synchronously updates the unified reboot window in persistent storage and memory cache while
     * preserving all existing reboot requests.
     *
     * @param window the new unified reboot window to persist
     * @throws IOException if writing to disk fails
     */
    @WorkerThread
    public void updateUnifiedRebootWindowSync(@NonNull RebootWindow window) throws IOException {
        RebootSchedulerStateProto currentState = readState();
        RebootSchedulerStateProto updatedState =
                currentState.toBuilder()
                        .setUnifiedRebootWindow(
                                RebootSchedulerProtoUtils.toRebootWindowProto(window))
                        .build();
        writeState(updatedState);
    }

    /**
     * Synchronously reads the persisted reboot scheduler state from disk or in-memory cache.
     *
     * @return the parsed {@link RebootSchedulerStateProto}, or a default instance if the file does
     *     not exist or cannot be read.
     */
    @NonNull
    private RebootSchedulerStateProto readState() {
        synchronized (mLock) {
            if (mCachedState != null) {
                return mCachedState;
            }
            if (!mStateAtomicFile.getBaseFile().exists()) {
                mCachedState = RebootSchedulerStateProto.getDefaultInstance();
                return mCachedState;
            }
            try (FileInputStream fis = mStateAtomicFile.openRead()) {
                mCachedState = RebootSchedulerStateProto.parseFrom(fis);
                return mCachedState;
            } catch (IOException e) {
                Log.e(TAG, "Failed to read reboot scheduler state from file", e);
                mCachedState = RebootSchedulerStateProto.getDefaultInstance();
                return mCachedState;
            }
        }
    }

    /**
     * Synchronously writes the given reboot scheduler state proto to disk and updates the in-memory
     * cache.
     *
     * @param state the state to persist
     * @throws IOException if writing to disk fails
     */
    private void writeState(@NonNull RebootSchedulerStateProto state) throws IOException {
        synchronized (mLock) {
            File parent = mStateAtomicFile.getBaseFile().getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            FileOutputStream fos = mStateAtomicFile.startWrite();
            try {
                state.writeTo(fos);
                mStateAtomicFile.finishWrite(fos);
                mCachedState = state;
            } catch (IOException e) {
                mStateAtomicFile.failWrite(fos);
                throw e;
            }
        }
    }
}
