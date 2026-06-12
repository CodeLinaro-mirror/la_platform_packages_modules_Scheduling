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

import android.scheduling.IPreparedRebootCallback;

/**
 * Interface for clients to receive notifications about reboot events from the RebootScheduler.
 * @hide
 */
oneway interface IRebootSchedulerListener {
    /**
     * Called when the system is prepared to reboot.
     *
     * The listener must respond to this event by invoking the provided {@link
     * IPreparedRebootCallback} to indicate whether it is ready for the reboot to proceed or if the
     * reboot should be aborted.
     *
     * @param tag that identifies the caller or the context of the reboot request
     * @param callback a callback to be used by the listener to respond to the preparation event
     */
    void onRebootPrepared(in String tag, in IPreparedRebootCallback callback);

    /**
     * Called when a previously prepared reboot is cancelled or aborted.
     *
     * @param tag that identifies the caller or the context of the cancelled reboot
     */
    void onRebootCancelled(in String tag);
}
