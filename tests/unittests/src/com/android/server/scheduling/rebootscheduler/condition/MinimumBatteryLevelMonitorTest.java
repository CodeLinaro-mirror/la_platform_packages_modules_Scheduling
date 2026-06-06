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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.Intent;
import android.os.BatteryManager;

import org.junit.Before;
import org.junit.Test;

public class MinimumBatteryLevelMonitorTest {

    private Context mContext;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
    }

    @Test
    public void testConstructor_noStickyIntent_initializesToDefaults() {
        // Arrange
        when(mContext.registerReceiver(any(), any())).thenReturn(null);

        // Act
        MinimumBatteryLevelMonitor monitor = new MinimumBatteryLevelMonitor(mContext);

        // Assert
        assertEquals(0, monitor.getCurrentBatteryPercentage());
        assertFalse(monitor.isMinimumBatteryMet(10));
    }

    @Test
    public void testConstructor_withStickyIntent_initializesCorrectly() {
        // Arrange
        Intent stickyIntent = new Intent(MinimumBatteryLevelMonitor.BATTERY_CHANGED_ACTION);
        stickyIntent.putExtra(BatteryManager.EXTRA_LEVEL, 45);
        stickyIntent.putExtra(BatteryManager.EXTRA_SCALE, 100);
        stickyIntent.putExtra(BatteryManager.EXTRA_PRESENT, true);
        when(mContext.registerReceiver(any(), any())).thenReturn(stickyIntent);

        // Act
        MinimumBatteryLevelMonitor monitor = new MinimumBatteryLevelMonitor(mContext);

        // Assert
        assertEquals(45, monitor.getCurrentBatteryPercentage());
        assertTrue(monitor.isMinimumBatteryMet(40));
        assertFalse(monitor.isMinimumBatteryMet(50));
    }

    @Test
    public void testOnBatteryChanged_validValues() {
        // Arrange
        when(mContext.registerReceiver(any(), any())).thenReturn(null);
        MinimumBatteryLevelMonitor monitor = new MinimumBatteryLevelMonitor(mContext);

        Intent intent = new Intent(MinimumBatteryLevelMonitor.BATTERY_CHANGED_ACTION);
        intent.putExtra(BatteryManager.EXTRA_LEVEL, 80);
        intent.putExtra(BatteryManager.EXTRA_SCALE, 100);
        intent.putExtra(BatteryManager.EXTRA_PRESENT, true);

        // Act
        monitor.onBatteryChanged(intent);

        // Assert
        assertEquals(80, monitor.getCurrentBatteryPercentage());
        assertTrue(monitor.isMinimumBatteryMet(80));
        assertFalse(monitor.isMinimumBatteryMet(85));
    }

    @Test
    public void testOnBatteryChanged_batteryNotPresent() {
        // Arrange
        when(mContext.registerReceiver(any(), any())).thenReturn(null);
        MinimumBatteryLevelMonitor monitor = new MinimumBatteryLevelMonitor(mContext);

        Intent intent = new Intent(MinimumBatteryLevelMonitor.BATTERY_CHANGED_ACTION);
        intent.putExtra(BatteryManager.EXTRA_LEVEL, 80);
        intent.putExtra(BatteryManager.EXTRA_SCALE, 100);
        intent.putExtra(BatteryManager.EXTRA_PRESENT, false); // battery absent

        // Act
        monitor.onBatteryChanged(intent);

        // Assert
        assertEquals(0, monitor.getCurrentBatteryPercentage());
        assertFalse(monitor.isMinimumBatteryMet(10));
    }

    @Test
    public void testOnBatteryChanged_invalidScale() {
        // Arrange
        when(mContext.registerReceiver(any(), any())).thenReturn(null);
        MinimumBatteryLevelMonitor monitor = new MinimumBatteryLevelMonitor(mContext);

        Intent intent = new Intent(MinimumBatteryLevelMonitor.BATTERY_CHANGED_ACTION);
        intent.putExtra(BatteryManager.EXTRA_LEVEL, 80);
        intent.putExtra(BatteryManager.EXTRA_SCALE, 0); // invalid scale
        intent.putExtra(BatteryManager.EXTRA_PRESENT, true);

        // Act
        monitor.onBatteryChanged(intent);

        // Assert
        assertEquals(-1, monitor.getCurrentBatteryPercentage());
        assertFalse(monitor.isMinimumBatteryMet(0));
    }
}
