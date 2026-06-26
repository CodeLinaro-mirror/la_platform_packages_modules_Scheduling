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

import android.scheduling.RebootClientId;
import android.scheduling.RebootRequestConditions;
import android.scheduling.RebootRequestMode;
import android.scheduling.RebootRequestMechanism;
import android.scheduling.RebootRequestUrgency;

/**
 * A request to schedule a reboot.
 * @hide
 */
@JavaDerive(equals=true, toString=true)
parcelable RebootRequest {
    /**
     * The identifier of the client initiating the reboot request.
     */
    RebootClientId clientId;

    /**
     * The epoch timestamp (in seconds) when the request was received.
     * This value is managed and populated by the system service; any client-provided
     * value will be discarded and overwritten.
     */
    long timestampSeconds;

    /**
     * A descriptive reason or explanation for the requested reboot.
     */
    String reason;

    /**
     * The minimum duration (in seconds) to wait before starting the reboot process.
     */
    long delaySeconds;

    /**
     * Indicates whether a client should be notified before reboot process begins.
     */
    boolean requiresPreRebootNotification;

    /**
     * The mechanism that will be used to perform the reboot.
     */
    RebootRequestMechanism mechanism;

    /**
     * The reboot strategy that will be used to fulfill the request.
     */
    RebootRequestMode mode;

    /**
     * The conditions that need to be met to reboot.
     */
    RebootRequestConditions conditions;

    /**
     * The urgency level of the reboot request.
     */
    RebootRequestUrgency urgency;
}
