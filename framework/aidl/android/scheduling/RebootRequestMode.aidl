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
 * Defines the scheduling strategy for a reboot request.
 * @hide
 */
@JavaDerive(toString=true)
@Backing(type="int")
enum RebootRequestMode {
    /**
     * The reboot will be executed as soon as the device is ready and all conditions are met.
     */
    IMMEDIATE_WHEN_READY = 0,

    /**
     * The reboot will be executed within a specific time window, provided all conditions are met.
     */
    WITHIN_WINDOW = 1
}
