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
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.util.Log;

import com.android.scheduling.flags.Flags;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Monitors the device's current battery level. The state is updated externally by passing received
 * battery intents. This class does not implement the {@link Condition} interface as it cannot
 * determine if the minimum battery level is met without external input.
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public class MinimumBatteryLevelMonitor {
  private static final String TAG = "MinimumBatteryLevelMonitor";

  private final AtomicInteger mCurrentBatteryPercentage = new AtomicInteger(-1);
  private final AtomicBoolean mIsBatteryPresent = new AtomicBoolean(true);

  public static final String BATTERY_CHANGED_ACTION = "android.intent.action.BATTERY_CHANGED";

  public MinimumBatteryLevelMonitor(Context context) {
    // Initialize the state with the current sticky Intent
    Intent batteryStatus =
        context.registerReceiver(null, new IntentFilter(BATTERY_CHANGED_ACTION));
    if (batteryStatus != null) {
      onBatteryChanged(batteryStatus);
    } else {
      mCurrentBatteryPercentage.set(-1);
      mIsBatteryPresent.set(false); // Assume not present if we can't get initial status
    }
  }

  /** Returns the unique identifier for this monitor. */
  public static ConditionIdentifier getId() {
    return ConditionIdentifier.MINIMUM_BATTERY_LEVEL;
  }

  /**
   * Updates the internal battery state based on an ACTION_BATTERY_CHANGED Intent. This method
   * should be called by a registered BroadcastReceiver.
   */
  public void onBatteryChanged(Intent intent) {
    int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
    int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
    boolean present = intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true);

    if (scale > 0) {
      mCurrentBatteryPercentage.set((level * 100) / scale);
    } else {
      mCurrentBatteryPercentage.set(-1); // Invalid scale
    }
    mIsBatteryPresent.set(present);
  }

  /**
   * Checks if the current battery level meets or exceeds the required minimum percentage.
   *
   * @param requiredBatteryPercentage The minimum battery percentage (0-100) needed.
   * @return true if the battery is present and the current percentage is >=
   *     requiredBatteryPercentage.
   */
  public boolean isMinimumBatteryMet(int requiredBatteryPercentage) {
    if (!mIsBatteryPresent.get()) {
      Log.w(TAG, "Battery not present, minimum battery level check fails.");
      return false;
    }
    int currentPercentage = mCurrentBatteryPercentage.get();
    if (currentPercentage == -1) {
      Log.w(TAG,"Battery percentage unknown, minimum battery level check fails.");
      return false;
    }
    return currentPercentage >= requiredBatteryPercentage;
  }

  /**
   * Returns the current battery level as a percentage (0-100). Returns -1 if the battery level is
   * unknown. Returns 0 if battery is not present.
   */
  public int getCurrentBatteryPercentage() {
    return mIsBatteryPresent.get() ? mCurrentBatteryPercentage.get() : 0;
  }
}
