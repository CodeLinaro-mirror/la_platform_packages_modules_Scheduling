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
 * Defines the urgency level for a reboot request. Different urgency levels will
 * cause different conditions to be checked before rebooting and more urgent
 * reboot requests will override the checks for less urgent ones.
 * @hide
 */
@JavaDerive(toString=true)
@Backing(type="int")
enum RebootRequestUrgency {
    /**
     * Standard urgency for routine maintenance or regular updates.
     */
    NORMAL = 0,

    /**
     * Indicates the reboot is required for applying security-sensitive updates.
     * This urgency level is reserved for security-sensitive updates and should
     * be used only by system components responsible for applying such updates.
     */
    SECURITY_SENSITIVE = 1,

    /**
     * Critical, highest priority. This urgency level is reserved for critical
     * updates that require immediate attention and should be used only by
     * system components responsible for applying such updates.
     */
    CRITICAL = 2,
}
