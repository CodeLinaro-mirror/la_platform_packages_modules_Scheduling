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
import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.os.Environment;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.util.Log;

import com.android.scheduling.flags.Flags;

import java.io.File;
import java.io.IOException;
import java.util.UUID;

/**
 * Monitors available storage space and checks if it meets a specified minimum in bytes.
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public class MinimumStorageSpaceMonitor {
    private static final String TAG = "MinStorageSpaceMonitor";

    private final StorageStatsManager mStorageStatsManager;
    private final StorageManager mStorageManager;

    public MinimumStorageSpaceMonitor(Context context) {
        mStorageStatsManager = context.getSystemService(StorageStatsManager.class);
        mStorageManager = context.getSystemService(StorageManager.class);
        if (mStorageStatsManager == null) {
            Log.e(TAG, "StorageStatsManager not found. Minimum storage checks will fail.");
        }
        if (mStorageManager == null) {
            Log.e(TAG, "StorageManager not found. Minimum storage checks will fail.");
        }
    }

    /**
     * Returns the unique identifier for this monitor.
     */
    public ConditionIdentifier getId() {
        return ConditionIdentifier.MINIMUM_STORAGE_SPACE;
    }

    /**
     * Returns the number of bytes currently available on the internal data storage.
     * Returns -1 if the available space could not be determined.
     */
    private long getAvailableInternalStorageBytes() {
        if (mStorageStatsManager == null || mStorageManager == null) {
            return -1;
        }
        try {
            // Get the UUID of the default internal storage.
            // Environment.getDataDirectory() points to /data
            UUID storageUuid = mStorageManager.getUuidForPath(Environment.getDataDirectory());
            return mStorageStatsManager.getFreeBytes(storageUuid);
        } catch (IOException e) {
            Log.e(TAG, "Error getting available storage bytes: " + e.getMessage());
            return -1;
        }
    }

    /**
     * Checks if the current available internal storage meets or exceeds the required minimum bytes.
     *
     * @param requiredBytes The minimum number of bytes required.
     * @return true if the available space is greater than or equal to requiredBytes.
     *         Returns false if space cannot be determined or is below the threshold.
     */
    public boolean isMinimumSpaceMet(long requiredBytes) {
        if (requiredBytes < 0) {
            Log.w(TAG, getId() + ": Invalid requiredBytes: " + requiredBytes +
                    ". Assuming condition is met.");
            return true;
        }

        long availableBytes = getAvailableInternalStorageBytes();

        if (availableBytes == -1) {
            Log.w(TAG, getId() + ": Could not determine available storage space.");
            return false;
        }

        Log.i(TAG, getId() + ": Required=" + requiredBytes + ", Available=" + availableBytes);
        return availableBytes >= requiredBytes;
    }
}