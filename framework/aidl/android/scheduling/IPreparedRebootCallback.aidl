/**
 * Copyright (c) 2021, The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package android.scheduling;

/**
 * Callback used by listeners to respond to a reboot preparation event.
 * @hide
 */
oneway interface IPreparedRebootCallback {
    /**
     * Indicates that the listener is ready for the reboot to proceed.
     */
    void onSuccess();

    /**
     * Indicates that the listener is not ready.
     *
     * @param reason A description of why the preparation failed.
     */
    void onFailure(in String reason);
}
