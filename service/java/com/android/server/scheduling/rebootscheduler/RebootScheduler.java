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
package com.android.server.scheduling.rebootscheduler;

import android.content.Context;
import android.content.pm.PackageManager;
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.util.Log;
import android.annotation.RequiresFlag;

import com.android.scheduling.flags.Flags;

@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_INTERNAL_IMPLEMENTATION)
public class RebootScheduler {
    private static String TAG = "RebootScheduler";

    private Context mContext;

    public RebootScheduler(Context context) {
        mContext = context;
    }

    public void scheduleReboot(RebootRequest request) {
        enforcePermissionsForRebootScheduling();
        Log.i(TAG, "scheduleReboot was called: " + request);
    }

    public void cancelReboot(RebootClientId clientId) {
        enforcePermissionsForRebootScheduling();
        Log.i(TAG, "cancelReboot was called by: " + clientId);
    }

    private void enforcePermissionsForRebootScheduling() {
        if (mContext.checkCallingOrSelfPermission(android.Manifest.permission.REBOOT)
                != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException(
                    "Caller must have "
                            + android.Manifest.permission.REBOOT
                            + " for scheduling a reboot.");
        }
    }
}
