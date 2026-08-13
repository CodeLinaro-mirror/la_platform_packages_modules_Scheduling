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
import android.content.ApexEnvironment;
import android.os.Handler;
import android.os.OutcomeReceiver;
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestMode;
import android.scheduling.RebootWindow;
import android.util.AtomicFile;
import android.util.Log;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.modules.utils.BackgroundThread;
import com.android.scheduling.flags.Flags;
import com.android.server.scheduling.rebootscheduler.RebootWindowGroup.UtcTimeInterval;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.TreeSet;

/**
 * Tracks and manages active reboot requests from various clients.
 *
 * <p>A client can have at most one active reboot request at any given time. If a client submits a
 * new request while an existing one is still active, the previous request will be overridden by the
 * new one.
 *
 * <p>This class is thread-safe. All state updates and disk persistence operations are synchronized
 * internally.
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
class RebootRequestTracker {
    private static final String TAG = "RebootScheduler";
    private static final String STATE_FILE_NAME = "reboot_scheduler_state.pb";

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private final TreeSet<RebootRequest> mImmediateRequests =
            new TreeSet<>(RebootRequestTracker::compareImmediateRequests);

    @GuardedBy("mLock")
    private final TreeSet<RebootRequest> mWindowRequests =
            new TreeSet<>(RebootRequestTracker::compareWindowRequests);

    @GuardedBy("mLock")
    private final HashMap<RebootClientId, RebootRequest> mClientRequests = new HashMap<>();

    @NonNull private final AtomicFile mStateFile;
    private final Handler mBackgroundHandler;

    public RebootRequestTracker() {
        this(
                new AtomicFile(
                        new File(
                                ApexEnvironment.getApexEnvironment("com.android.scheduling")
                                        .getDeviceProtectedDataDir(),
                                STATE_FILE_NAME)),
                BackgroundThread.getHandler());
    }

    @VisibleForTesting
    public RebootRequestTracker(@NonNull AtomicFile stateFile, @NonNull Handler backgroundHandler) {
        mStateFile = stateFile;
        mBackgroundHandler = backgroundHandler;
    }

    /**
     * Retrieves the active reboot request for the given client.
     *
     * @param clientId the ID of the client
     * @return the {@link RebootRequest} associated with the client, or null if none exists
     */
    @Nullable
    RebootRequest getClientRequest(@NonNull RebootClientId clientId) {
        synchronized (mLock) {
            return mClientRequests.get(clientId);
        }
    }

    /**
     * Adds a new reboot request asynchronously, persisting to disk first before updating state.
     *
     * @param request the {@link RebootRequest} to add
     * @param receiver receiver to be notified on persistence outcome
     */
    void addRequest(
            @NonNull RebootRequest request, @NonNull OutcomeReceiver<Void, Exception> receiver) {
        mBackgroundHandler.post(
                () -> {
                    RebootSchedulerStateProto stateProto;
                    synchronized (mLock) {
                        stateProto = buildStateProtoWithAddedRequest(request);
                    }
                    try {
                        persistStateSync(stateProto);
                        synchronized (mLock) {
                            addRequestInternal(request);
                        }
                        receiver.onResult(null);
                    } catch (IOException e) {
                        Log.e(
                                TAG,
                                "Failed to persist reboot request for client " + request.clientId,
                                e);
                        receiver.onError(e);
                    }
                });
    }

    /**
     * Removes the active reboot request for the given client asynchronously.
     *
     * @param clientId the ID of the client whose request should be removed
     * @param receiver receiver to be notified on persistence outcome
     */
    void removeRequest(
            @NonNull RebootClientId clientId, @NonNull OutcomeReceiver<Void, Exception> receiver) {
        mBackgroundHandler.post(
                () -> {
                    boolean requestExists;
                    RebootSchedulerStateProto stateProto;
                    synchronized (mLock) {
                        requestExists = mClientRequests.containsKey(clientId);
                    }
                    if (!requestExists) {
                        receiver.onResult(null);
                        return;
                    }
                    synchronized (mLock) {
                        stateProto = buildStateProtoWithRemovedRequest(clientId);
                    }
                    try {
                        persistStateSync(stateProto);
                        synchronized (mLock) {
                            removeRequestInternal(clientId);
                        }
                        receiver.onResult(null);
                    } catch (IOException e) {
                        Log.e(
                                TAG,
                                "Failed to persist reboot request removal for client " + clientId,
                                e);
                        receiver.onError(e);
                    }
                });
    }

    /**
     * Finds the earliest group of reboot requests that can be executed within a reboot window.
     *
     * <p>This method evaluates the window-based requests and groups those that can be executed
     * during the same UTC time interval, ensuring that the reboot does not happen before the
     * specified minimum reboot time.
     *
     * @param rebootWindow daily time window for reboots
     * @param zoneId the timezone in which the reboot window applies
     * @param earliestRebootTime the earliest absolute time the reboot is allowed to occur
     * @return a {@link RebootWindowGroup} containing the time interval and requests, or null if no
     *     window requests are pending
     */
    @Nullable
    RebootWindowGroup findEarliestRebootWindowGroup(
            @NonNull RebootWindow rebootWindow,
            @NonNull ZoneId zoneId,
            @NonNull Instant earliestRebootTime) {

        synchronized (mLock) {
            if (mWindowRequests.isEmpty()) {
                return null;
            }

            long earliestTimestampSeconds =
                    Math.max(
                            earliestRebootTime.toEpochMilli() / 1000,
                            RebootTimeUtils.computeMinTimestampSeconds(mWindowRequests.first()));

            UtcTimeInterval rebootInterval =
                    RebootTimeUtils.computeRebootInterval(
                            earliestTimestampSeconds, rebootWindow, zoneId);

            ArrayList<RebootRequest> requests = new ArrayList<>();
            for (RebootRequest request : mWindowRequests) {
                long requestTimestampSeconds =
                        Math.max(
                                earliestTimestampSeconds,
                                RebootTimeUtils.computeMinTimestampSeconds(request));

                UtcTimeInterval interval =
                        RebootTimeUtils.computeRebootInterval(
                                requestTimestampSeconds, rebootWindow, zoneId);

                if (interval.startsAfter(rebootInterval)) {
                    break;
                }
                requests.add(request);
            }

            return new RebootWindowGroup(rebootInterval, requests);
        }
    }

    /**
     * Retrieves all active reboot requests.
     *
     * @return a list of all active {@link RebootRequest}s
     */
    List<RebootRequest> getAllRebootRequests() {
        synchronized (mLock) {
            return new ArrayList<>(mClientRequests.values());
        }
    }

    @GuardedBy("mLock")
    private RebootSchedulerStateProto buildStateProtoWithAddedRequest(
            @NonNull RebootRequest newRequest) {
        RebootSchedulerStateProto.Builder stateBuilder = RebootSchedulerStateProto.newBuilder();

        for (RebootRequest request : mImmediateRequests) {
            if (!request.clientId.equals(newRequest.clientId)) {
                // TODO(b/543775831): Refine error handling for persistence layer
                stateBuilder.addImmediateRequests(
                        RebootSchedulerProtoUtils.toRebootRequestProto(request));
            }
        }
        for (RebootRequest request : mWindowRequests) {
            if (!request.clientId.equals(newRequest.clientId)) {
                // TODO(b/543775831): Refine error handling for persistence layer
                stateBuilder.addWindowRequests(
                        RebootSchedulerProtoUtils.toRebootRequestProto(request));
            }
        }

        if (newRequest.mode == RebootRequestMode.IMMEDIATE_WHEN_READY) {
            // TODO(b/543775831): Refine error handling for persistence layer
            stateBuilder.addImmediateRequests(
                    RebootSchedulerProtoUtils.toRebootRequestProto(newRequest));
        } else if (newRequest.mode == RebootRequestMode.WITHIN_WINDOW) {
            // TODO(b/543775831): Refine error handling for persistence layer
            stateBuilder.addWindowRequests(
                    RebootSchedulerProtoUtils.toRebootRequestProto(newRequest));
        }

        return stateBuilder.build();
    }

    @GuardedBy("mLock")
    private RebootSchedulerStateProto buildStateProtoWithRemovedRequest(
            @NonNull RebootClientId clientId) {
        RebootSchedulerStateProto.Builder stateBuilder = RebootSchedulerStateProto.newBuilder();

        for (RebootRequest request : mImmediateRequests) {
            if (!request.clientId.equals(clientId)) {
                // TODO(b/543775831): Refine error handling for persistence layer
                stateBuilder.addImmediateRequests(
                        RebootSchedulerProtoUtils.toRebootRequestProto(request));
            }
        }
        for (RebootRequest request : mWindowRequests) {
            if (!request.clientId.equals(clientId)) {
                // TODO(b/543775831): Refine error handling for persistence layer
                stateBuilder.addWindowRequests(
                        RebootSchedulerProtoUtils.toRebootRequestProto(request));
            }
        }

        return stateBuilder.build();
    }

    private void persistStateSync(RebootSchedulerStateProto stateProto) throws IOException {
        File parent = mStateFile.getBaseFile().getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        FileOutputStream fos = mStateFile.startWrite();
        try {
            stateProto.writeTo(fos);
            mStateFile.finishWrite(fos);
        } catch (IOException e) {
            mStateFile.failWrite(fos);
            throw e;
        }
    }

    @GuardedBy("mLock")
    private void addRequestInternal(@NonNull RebootRequest request) {
        removeRequestInternal(request.clientId);

        int mode = request.mode;
        if (mode == RebootRequestMode.IMMEDIATE_WHEN_READY) {
            mImmediateRequests.add(request);
        } else if (mode == RebootRequestMode.WITHIN_WINDOW) {
            mWindowRequests.add(request);
        }
        mClientRequests.put(request.clientId, request);
    }

    @GuardedBy("mLock")
    private boolean removeRequestInternal(@NonNull RebootClientId clientId) {
        RebootRequest request = mClientRequests.get(clientId);
        if (request == null) {
            return false;
        }

        int mode = request.mode;
        if (mode == RebootRequestMode.IMMEDIATE_WHEN_READY) {
            mImmediateRequests.remove(request);
        } else if (mode == RebootRequestMode.WITHIN_WINDOW) {
            mWindowRequests.remove(request);
        }
        mClientRequests.remove(clientId);
        return true;
    }

    private static int compareImmediateRequests(RebootRequest r1, RebootRequest r2) {
        if (r1.timestampSeconds == r2.timestampSeconds) {
            return r1.clientId.equals(r2.clientId) ? 0 : -1;
        }
        return r1.timestampSeconds < r2.timestampSeconds ? -1 : 1;
    }

    private static int compareWindowRequests(RebootRequest r1, RebootRequest r2) {
        long timestamp1 = RebootTimeUtils.computeMinTimestampSeconds(r1);
        long timestamp2 = RebootTimeUtils.computeMinTimestampSeconds(r2);

        if (timestamp1 == timestamp2) {
            return r1.clientId.equals(r2.clientId) ? 0 : -1;
        }
        return timestamp1 < timestamp2 ? -1 : 1;
    }
}
