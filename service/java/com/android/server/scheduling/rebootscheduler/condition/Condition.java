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
package com.android.server.scheduling.rebootscheduler.condition;

import android.annotation.RequiresFlag;
import android.content.Intent;

import com.android.scheduling.flags.Flags;
import com.android.server.scheduling.rebootscheduler.condition.Engine;

import java.util.List;

/**
 * Interface for conditions that must be met before a reboot can be performed.
 * Implementations of this interface will be used by the {@link Engine} to monitor the state of the
 * system and determine if a reboot should be performed.
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_INTERNAL_IMPLEMENTATION)
public interface Condition {
    /** The unique identifier for the charging required condition. */
    String CHARGING_REQUIRED_ID = "ChargingRequiredCondition";

    /** The unique identifier for the no alarm in 10 minutes condition. */
    String NO_ALARM_IN_TEN_MINUTES_ID = "NoAlarmInTenMinutesCondition";

    /** The unique identifier for the device not in SOS mode condition. */
    String DEVICE_NOT_IN_SOS_MODE_ID = "DeviceNotInSosModeCondition";

    /**
     * Returns whether the condition is currently met.
     *
     * @return true if the condition is met. Reboot requests will depend on multiple conditions,
     *     and will only be scheduled if all conditions are met for the type of reboot request.
     */
    boolean isMet();

    /**
     * Returns the Intent actions that this condition depends on.
     *
     * @return A list of intent action strings, or an empty list if the condition does not depend on
     *         external broadcast intents to update its state.
     */
    List<String> getIntentActions();

    /**
     * Updates the internal state of the condition based on the provided Intent.
     * This is typically called when the system receives a broadcast matching one of the actions
     * returned by {@link #getIntentActions()}.
     *
     * @param intent The intent received from the OS.
     */
    void updateState(Intent intent);

    /**
     * Returns the unique identifier for this condition.
     *
     * @return The condition's unique string ID.
     */
    String getId();
}
