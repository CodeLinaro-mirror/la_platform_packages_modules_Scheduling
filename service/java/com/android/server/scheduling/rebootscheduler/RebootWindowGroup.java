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

import android.annotation.RequiresFlag;
import android.scheduling.RebootRequest;

import com.android.scheduling.flags.Flags;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Represents a group of reboot requests that are scheduled to happen inside the same reboot window.
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_INTERNAL_IMPLEMENTATION)
class RebootWindowGroup {

    private final UtcTimeInterval mTimeInterval;
    private final List<RebootRequest> mRequests;

    /**
     * Constructs a new {@code RebootWindowGroup}.
     *
     * @param timeInterval the UTC time interval during which the reboot window occurs
     * @param requests the list of reboot requests scheduled within this window
     */
    RebootWindowGroup(UtcTimeInterval timeInterval, List<RebootRequest> requests) {
        mTimeInterval = timeInterval;
        mRequests = requests;
    }

    /**
     * @return the UTC time interval representing the reboot window
     */
    UtcTimeInterval getTimeInterval() {
        return mTimeInterval;
    }

    /**
     * @return the list of reboot requests grouped in this window
     */
    List<RebootRequest> getRequests() {
        return mRequests;
    }

    /** Represents a specific time interval in UTC. */
    static class UtcTimeInterval {
        private final Instant mStartTime;
        private final Instant mEndTime;

        /**
         * Constructs a new {@code UtcTimeInterval} from start and end timestamps.
         *
         * @param startTimestampSeconds the start of the interval in seconds since the epoch
         * @param endTimestampSeconds the end of the interval in seconds since the epoch
         */
        UtcTimeInterval(long startTimestampSeconds, long endTimestampSeconds) {
            mStartTime = Instant.ofEpochSecond(startTimestampSeconds);
            mEndTime = Instant.ofEpochSecond(endTimestampSeconds);
        }

        /**
         * Constructs a new {@code UtcTimeInterval} from start and end {@link Instant}s.
         *
         * @param begin the start instant of the interval
         * @param end the end instant of the interval
         */
        UtcTimeInterval(Instant begin, Instant end) {
            mStartTime = begin;
            mEndTime = end;
        }

        /**
         * @return the start {@link Instant} of the interval
         */
        Instant getStartTime() {
            return mStartTime;
        }

        /**
         * @return the end {@link Instant} of the interval
         */
        Instant getEndTime() {
            return mEndTime;
        }

        /**
         * Checks if this interval starts before the given interval.
         *
         * @param interval the other interval to compare against
         * @return true if this interval's start time is strictly before the other's start time
         */
        boolean startsBefore(UtcTimeInterval interval) {
            return mStartTime.isBefore(interval.mStartTime);
        }

        /**
         * Checks if this interval starts after the given interval.
         *
         * @param interval the other interval to compare against
         * @return true if this interval's start time is strictly after the other's start time
         */
        boolean startsAfter(UtcTimeInterval interval) {
            return mStartTime.isAfter(interval.mStartTime);
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof UtcTimeInterval)) {
                return false;
            }
            UtcTimeInterval that = (UtcTimeInterval) obj;

            return this.mStartTime.equals(that.mStartTime) && this.mEndTime.equals(that.mEndTime);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mStartTime, mEndTime);
        }
    }
}
