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

import android.scheduling.IRequestRebootReadinessStatusListener;
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.UnifiedRebootWindow;

/**
 * The service that holds both the implementation for reboot readiness and reboot scheduler.
 * The reboot scheduler was implemented on top of this service in order to achieve
 * backward-compatibility. For a new separate system service a new SEPolicy declaration is
 * needed, which is directly tied to am Android platform release.
 * @hide
 */
interface IRebootReadinessManager {
    /** Reboot readiness implementation */
    void markRebootPending(in String callingPackage);
    void cancelPendingReboot(in String callingPackage);
    boolean isReadyToReboot();
    void addRequestRebootReadinessStatusListener(in IRequestRebootReadinessStatusListener listener);
    void removeRequestRebootReadinessStatusListener(
            in IRequestRebootReadinessStatusListener listener);

    /** Reboot scheduler implementation */
    void scheduleReboot(in RebootRequest request);
    void cancelReboot(in RebootClientId clientId);
    UnifiedRebootWindow getUnifiedRebootWindow();
    void setUnifiedRebootWindow(in UnifiedRebootWindow window);
    RebootRequest getScheduledReboot(in RebootClientId clientId);
}
