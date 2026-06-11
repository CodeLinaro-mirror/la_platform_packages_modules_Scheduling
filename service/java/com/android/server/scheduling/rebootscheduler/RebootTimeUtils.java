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
import android.scheduling.RebootWindow;

import com.android.scheduling.flags.Flags;
import com.android.server.scheduling.rebootscheduler.RebootWindowGroup.UtcTimeInterval;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** Utility class containing helper methods for time calculations related to reboot scheduling. */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
final class RebootTimeUtils {

    /**
     * Computes the UTC time interval for a given reboot window such that the interval ends strictly
     * after the specified minimum timestamp.
     *
     * @param minimumTimestampSeconds the minimum time (in seconds since the epoch) after which the
     *     reboot should occur
     * @param rebootWindow the reboot window within which the reboot time will be placed
     * @param zoneId the timezone in which the reboot window applies
     * @return the computed {@link UtcTimeInterval} representing the actual UTC start and end times
     */
    static UtcTimeInterval computeRebootInterval(
            long minimumTimestampSeconds, RebootWindow rebootWindow, ZoneId zoneId) {

        Instant minimumTimeInstant = Instant.ofEpochSecond(minimumTimestampSeconds);
        LocalDate minimumLocalDate = minimumTimeInstant.atZone(zoneId).toLocalDate();

        // Construct the window start and end ZonedDateTime for the current date
        ZonedDateTime windowStartDateTime =
                ZonedDateTime.of(minimumLocalDate, rebootWindow.getStartTime(), zoneId);
        ZonedDateTime windowEndDateTime =
                ZonedDateTime.of(minimumLocalDate, rebootWindow.getEndTime(), zoneId);

        // Handle windows that span midnight (e.g., 22:00 to 02:00)
        if (windowEndDateTime.isBefore(windowStartDateTime)
                || windowEndDateTime.equals(windowStartDateTime)) {
            windowEndDateTime = windowEndDateTime.plusDays(1);
        }

        Instant windowStartInstant = windowStartDateTime.toInstant();
        Instant windowEndInstant = windowEndDateTime.toInstant();

        if (!minimumTimeInstant.isBefore(windowEndInstant)) {
            windowStartInstant = windowStartInstant.plus(Duration.ofDays(1));
            windowEndInstant = windowEndInstant.plus(Duration.ofDays(1));
        }

        return new UtcTimeInterval(windowStartInstant, windowEndInstant);
    }

    /**
     * Checks whether a specific local time falls within a given reboot window. This method
     * correctly handles windows that span across midnight.
     *
     * @param time the local time to check
     * @param window the reboot window
     * @return {@code true} if the time is within the window, {@code false} otherwise
     */
    static boolean isTimeInRebootWindow(LocalTime time, RebootWindow window) {
        LocalTime startTime = window.getStartTime();
        LocalTime endTime = window.getEndTime();

        if (startTime.isBefore(endTime) || startTime.equals(endTime)) {
            return !time.isBefore(startTime) && !time.isAfter(endTime);
        } else {
            return !time.isBefore(startTime) || !time.isAfter(endTime);
        }
    }

    /**
     * Computes the minimum timestamp in seconds when a reboot request is eligible to be executed.
     *
     * @param request the reboot request
     * @return the minimum eligible timestamp in seconds since the epoch
     */
    static long computeMinTimestampSeconds(RebootRequest request) {
        return request.timestampSeconds + request.delaySeconds;
    }

    private RebootTimeUtils() {}
}
