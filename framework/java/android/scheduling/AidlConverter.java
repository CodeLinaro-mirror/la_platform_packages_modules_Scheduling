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

import java.time.LocalTime;

import com.android.scheduling.flags.Flags;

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

    /** Converts a {@link UnifiedRebootWindow} AIDL type to a {@link RebootWindow} POJO. */
    @NonNull
    public static RebootWindow toRebootWindow(@NonNull UnifiedRebootWindow window) {
        return new RebootWindow(
                LocalTime.ofSecondOfDay(window.startTimeMinutesOfDay * 60L),
                LocalTime.ofSecondOfDay(window.endTimeMinutesOfDay * 60L));
    }

    private AidlConverter() {}
}
