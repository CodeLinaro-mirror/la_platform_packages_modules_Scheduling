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
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestMode;
import android.scheduling.RebootWindow;

import com.android.scheduling.flags.Flags;
import com.android.server.scheduling.rebootscheduler.RebootWindowGroup.UtcTimeInterval;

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
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
class RebootRequestTracker {
    private TreeSet<RebootRequest> mImmediateRequests =
            new TreeSet<>(RebootRequestTracker::compareImmediateRequests);
    private TreeSet<RebootRequest> mWindowRequests =
            new TreeSet<>(RebootRequestTracker::compareWindowRequests);

    private HashMap<RebootClientId, RebootRequest> mClientRequests = new HashMap<>();

    /**
     * Retrieves the active reboot request for the given client.
     *
     * @param clientId the ID of the client
     * @return the {@link RebootRequest} associated with the client, or null if none exists
     */
    @Nullable
    RebootRequest getClientRequest(@NonNull RebootClientId clientId) {
        return mClientRequests.get(clientId);
    }

    /**
     * Adds a new reboot request, replacing any existing request from the same client.
     *
     * @param request the {@link RebootRequest} to add
     */
    void addRequest(@NonNull RebootRequest request) {
        removeRequest(request.clientId);

        int mode = request.mode;
        if (mode == RebootRequestMode.IMMEDIATE_WHEN_READY) {
            mImmediateRequests.add(request);
        } else if (mode == RebootRequestMode.WITHIN_WINDOW) {
            mWindowRequests.add(request);
        }
        mClientRequests.put(request.clientId, request);
    }

    /**
     * Removes the active reboot request for the given client.
     *
     * @param clientId the ID of the client whose request should be removed
     */
    void removeRequest(@NonNull RebootClientId clientId) {
        RebootRequest request = mClientRequests.get(clientId);
        if (request == null) {
            return;
        }

        int mode = request.mode;
        if (mode == RebootRequestMode.IMMEDIATE_WHEN_READY) {
            mImmediateRequests.remove(request);
        } else if (mode == RebootRequestMode.WITHIN_WINDOW) {
            mWindowRequests.remove(request);
        }
        mClientRequests.remove(clientId);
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

    /**
     * Retrieves all active reboot requests.
     *
     * @return a list of all active {@link RebootRequest}s
     */
    List<RebootRequest> getAllRebootRequests() {
        return new ArrayList<>(mClientRequests.values());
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
