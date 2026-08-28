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
package android.scheduling;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.RequiresFlag;

import com.android.scheduling.flags.Flags;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalTime;

/**
 * Helper class for converting between POJOs and AIDL types.
 *
 * @hide
 */
@Hide
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public final class AidlConverter {

    /** Converts a {@link RebootWindow} POJO to a {@link UnifiedRebootWindow} AIDL type. */
    @NonNull
    public static UnifiedRebootWindow toUnifiedRebootWindow(@NonNull RebootWindow window) {
        UnifiedRebootWindow requestWindow = new UnifiedRebootWindow();
        requestWindow.startTimeMinutesOfDay =
                window.getStartTime().getHour() * 60 + window.getStartTime().getMinute();
        requestWindow.endTimeMinutesOfDay =
                window.getEndTime().getHour() * 60 + window.getEndTime().getMinute();
        return requestWindow;
    }

    /**
     * Converts a {@link UnifiedRebootWindow} AIDL type to a {@link RebootWindow} POJO.
     *
     * @throws IllegalArgumentException if the start or end time values are invalid.
     */
    @NonNull
    public static RebootWindow toRebootWindow(@NonNull UnifiedRebootWindow window) {
        try {
            return new RebootWindow(
                    LocalTime.ofSecondOfDay(window.startTimeMinutesOfDay * 60L),
                    LocalTime.ofSecondOfDay(window.endTimeMinutesOfDay * 60L));
        } catch (DateTimeException e) {
            throw new IllegalArgumentException(
                    "Invalid minutes of day for UnifiedRebootWindow: " + window, e);
        }
    }

    /**
     * Converts a {@link RebootRequest} AIDL type to a {@link RebootParams} POJO.
     *
     * @throws IllegalArgumentException if the input is invalid (e.g., invalid mode or mechanism)
     */
    @NonNull
    public static RebootParams toRebootParams(@NonNull RebootRequest request) {
        RebootConditions conditions =
                new RebootConditions.Builder()
                        .setChargingRequired(request.conditions.isChargingRequired)
                        .setMinimumStorageBytes(request.conditions.minimumSpaceBytes)
                        .setMinimumBatteryPercentage(request.conditions.minimumBatteryPercentage)
                        .build();

        RebootParams.Builder builder =
                new RebootParams.Builder(request.reason, conditions)
                        .setPreRebootNotificationRequired(request.requiresPreRebootNotification);

        if (request.delaySeconds > 0) {
            builder.setDelay(Duration.ofSeconds(request.delaySeconds));
        }

        int mode =
                switch (request.mode) {
                    case RebootRequestMode.IMMEDIATE_WHEN_READY ->
                            RebootParams.REBOOT_MODE_IMMEDIATE_WHEN_READY;
                    case RebootRequestMode.WITHIN_WINDOW -> RebootParams.REBOOT_MODE_WITHIN_WINDOW;
                    default -> {
                        throw new IllegalArgumentException("Invalid reboot request mode value");
                    }
                };
        builder.setMode(mode);

        int mechanism =
                switch (request.mechanism) {
                    case RebootRequestMechanism.RESUME_ON_REBOOT ->
                            RebootParams.REBOOT_MECHANISM_RESUME_ON_REBOOT;
                    case RebootRequestMechanism.REGULAR_REBOOT ->
                            RebootParams.REBOOT_MECHANISM_REGULAR_REBOOT;
                    default -> {
                        throw new IllegalArgumentException(
                                "Invalid reboot request mechanism value");
                    }
                };
        builder.setMechanism(mechanism);

        return builder.build();
    }

    private AidlConverter() {}
}
