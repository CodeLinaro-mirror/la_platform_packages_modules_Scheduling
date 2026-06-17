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

/** Identifiers for all reboot conditions. */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public enum ConditionIdentifier {
    UNSPECIFIED,
    CHARGING_REQUIRED,
    NO_ALARM_IN_TEN_MINUTES,
    DEVICE_NOT_IN_SOS_MODE,
    DEVICE_NOT_IN_CALL,
    DEVICE_IDLE,
    MINIMUM_BATTERY_LEVEL,
    MINIMUM_STORAGE_SPACE,
    NETWORK_AVAILABILITY
}
