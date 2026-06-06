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

/**
 * Encapsulates the prerequisites required for a scheduled reboot to proceed.
 * The system evaluates these conditions prior to execution, and the reboot is initiated
 * only if all specified criteria are satisfied.
 * @hide
 */
@JavaDerive(equals=true, toString=true)
parcelable RebootRequestConditions {
    /**
     * Indicates whether the device must be connected to a power source for the reboot
     * to proceed.
     */
    boolean isChargingRequired;

    /**
     * The minimum available storage space (in bytes) required on the device before
     * initiating the reboot.
     */
    long minimumSpaceBytes;

    /**
     * The minimum battery charge level (as a percentage) required for the reboot
     * to safely execute. Valid values are between 10 and 100, inclusive.
     */
    int minimumBatteryPercentage;
}
