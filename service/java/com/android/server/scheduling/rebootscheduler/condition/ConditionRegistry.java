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
import com.android.scheduling.flags.Flags;

/** Registry keeping track of all condition identifiers. */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public final class ConditionRegistry {
    private ConditionRegistry() {}

    /** The unique identifier for the charging required condition. */
    public static final String CHARGING_REQUIRED_ID = "ChargingRequiredCondition";

    /** The unique identifier for the no alarm in 10 minutes condition. */
    public static final String NO_ALARM_IN_TEN_MINUTES_ID = "NoAlarmInTenMinutesCondition";

    /** The unique identifier for the device not in SOS mode condition. */
    public static final String DEVICE_NOT_IN_SOS_MODE_ID = "DeviceNotInSosModeCondition";

    /** The unique identifier for the device not in call condition. */
    public static final String DEVICE_NOT_IN_CALL_ID = "DeviceNotInCallCondition";

    /** The unique identifier for the device idle condition. */
    public static final String DEVICE_IDLE_ID = "DeviceIdleCondition";

    /** The unique identifier for the minimum battery level condition. */
    public static final String MINIMUM_BATTERY_LEVEL_ID = "MinimumBatteryLevelCondition";

    /** The unique identifier for the minimum storage space condition. */
    public static final String MINIMUM_STORAGE_SPACE_ID = "MinimumStorageSpaceCondition";

    /** The unique identifier for the network availability condition. */
    public static final String NETWORK_AVAILABILITY_ID = "NetworkAvailabilityCondition";
}

