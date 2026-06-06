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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.PowerManager;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

public class DeviceIdleConditionTest {

    private Context mContext;
    private PowerManager mPowerManager;
    private AudioManager mAudioManager;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mPowerManager = mock(PowerManager.class);
        mAudioManager = mock(AudioManager.class);
        when(mContext.getSystemService(PowerManager.class)).thenReturn(mPowerManager);
        when(mContext.getSystemService(AudioManager.class)).thenReturn(mAudioManager);
        when(mAudioManager.isMusicActive()).thenReturn(false);
    }

    @Test
    public void testInitialState_idleModeActive() {
        // Arrange
        when(mPowerManager.isDeviceIdleMode()).thenReturn(true);
        when(mPowerManager.isInteractive()).thenReturn(true);

        // Act
        Condition condition = DeviceIdleCondition.create(mContext);

        // Assert
        assertTrue("Condition should be met initially when device idle mode is active",
            condition.isMet());
    }

    @Test
    public void testInitialState_notInteractive() {
        // Arrange
        when(mPowerManager.isDeviceIdleMode()).thenReturn(false);
        when(mPowerManager.isInteractive()).thenReturn(false);

        // Act
        Condition condition = DeviceIdleCondition.create(mContext);

        // Assert
        assertTrue("Condition should be met initially when screen/device is non-interactive",
            condition.isMet());
    }

    @Test
    public void testInitialState_activeAndInteractive() {
        // Arrange
        when(mPowerManager.isDeviceIdleMode()).thenReturn(false);
        when(mPowerManager.isInteractive()).thenReturn(true);

        // Act
        Condition condition = DeviceIdleCondition.create(mContext);

        // Assert
        assertFalse("Condition should NOT be met initially when active and interactive",
            condition.isMet());
    }

    @Test
    public void testInitialState_nullPowerManager() {
        // Arrange
        when(mContext.getSystemService(PowerManager.class)).thenReturn(null);

        // Act
        Condition condition = DeviceIdleCondition.create(mContext);

        // Assert
        assertTrue("Condition should default to met when PowerManager is null", condition.isMet());
    }

    @Test
    public void testGetIntentActions() {
        // Arrange
        Condition condition = DeviceIdleCondition.create(mContext);

        // Act
        List<String> actions = condition.getIntentActions();

        // Assert
        assertEquals(3, actions.size());
        assertTrue(actions.contains(Intent.ACTION_SCREEN_ON));
        assertTrue(actions.contains(Intent.ACTION_SCREEN_OFF));
        assertTrue(actions.contains(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED));
    }

    @Test
    public void testGetId() {
        // Arrange
        Condition condition = DeviceIdleCondition.create(mContext);

        // Act & Assert
        assertEquals(ConditionRegistry.DEVICE_IDLE_ID, condition.getId());
    }

    @Test
    public void testUpdateState_ScreenOn() {
        // Arrange
        when(mPowerManager.isDeviceIdleMode()).thenReturn(false);
        when(mPowerManager.isInteractive()).thenReturn(false);
        Condition condition = DeviceIdleCondition.create(mContext);
        assertTrue(condition.isMet());

        // Act
        when(mPowerManager.isInteractive()).thenReturn(true); // screen turned on
        Intent intent = new Intent(Intent.ACTION_SCREEN_ON);
        condition.updateState(intent);

        // Assert
        assertFalse("Condition should become false when screen turns on", condition.isMet());
    }

    @Test
    public void testUpdateState_ScreenOff() {
        // Arrange
        when(mPowerManager.isDeviceIdleMode()).thenReturn(false);
        when(mPowerManager.isInteractive()).thenReturn(true);
        Condition condition = DeviceIdleCondition.create(mContext);
        assertFalse(condition.isMet());

        // Act
        when(mPowerManager.isInteractive()).thenReturn(false); // screen turned off
        Intent intent = new Intent(Intent.ACTION_SCREEN_OFF);
        condition.updateState(intent);

        // Assert
        assertTrue("Condition should become true when screen turns off", condition.isMet());
    }

    @Test
    public void testUpdateState_DeviceIdleModeChanged_toActive() {
        // Arrange
        when(mPowerManager.isDeviceIdleMode()).thenReturn(false);
        when(mPowerManager.isInteractive()).thenReturn(true);
        Condition condition = DeviceIdleCondition.create(mContext);
        assertFalse(condition.isMet());

        // Change stub so deep idle is now active
        when(mPowerManager.isDeviceIdleMode()).thenReturn(true);
        Intent intent = new Intent(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED);

        // Act
        condition.updateState(intent);

        // Assert
        assertTrue("Condition should update state dynamically based on PowerManager values upon IDLE_MODE_CHANGED", condition.isMet());
    }

    @Test
    public void testUpdateState_DeviceIdleModeChanged_toInactive() {
        // Arrange
        when(mPowerManager.isDeviceIdleMode()).thenReturn(true);
        when(mPowerManager.isInteractive()).thenReturn(true);
        Condition condition = DeviceIdleCondition.create(mContext);
        assertTrue(condition.isMet());

        // Change stub so deep idle is inactive
        when(mPowerManager.isDeviceIdleMode()).thenReturn(false);
        Intent intent = new Intent(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED);

        // Act
        condition.updateState(intent);

        // Assert
        assertFalse("Condition should update to false when base properties indicate active/interactive use",
             condition.isMet());
    }

    @Test
    public void testUpdateState_unrelatedIntent_ignored() {
        // Arrange
        when(mPowerManager.isDeviceIdleMode()).thenReturn(true);
        Condition condition = DeviceIdleCondition.create(mContext);
        assertTrue(condition.isMet());

        Intent unrelatedIntent = new Intent(Intent.ACTION_BATTERY_CHANGED);

        // Act
        condition.updateState(unrelatedIntent);

        // Assert
        assertTrue("Unrelated broadcasts should be ignored and not affect internal condition state",
            condition.isMet());
    }

    @Test
    public void testInitialState_screenOffButMusicActive_isNotIdle() {
        // Arrange
        when(mPowerManager.isDeviceIdleMode()).thenReturn(false);
        when(mPowerManager.isInteractive()).thenReturn(false); // UI is idle (screen off)
        when(mAudioManager.isMusicActive()).thenReturn(true); // Background music active

        // Act
        Condition condition = DeviceIdleCondition.create(mContext);

        // Assert
        assertFalse("Condition should NOT be met when background music is active, even if screen is off",
            condition.isMet());
    }

    @Test
    public void testAudioPlaybackCallback_updatesStateOnPlaybackConfigChanged() {
        // Arrange
        when(mPowerManager.isDeviceIdleMode()).thenReturn(false);
        when(mPowerManager.isInteractive()).thenReturn(false); // UI is idle
        when(mAudioManager.isMusicActive()).thenReturn(false); // Audio initially idle

        // Capture the registered callback
        ArgumentCaptor<AudioManager.AudioPlaybackCallback> callbackCaptor =
                ArgumentCaptor.forClass(AudioManager.AudioPlaybackCallback.class);

        Condition condition = DeviceIdleCondition.create(mContext);
        assertTrue(condition.isMet());

        verify(mAudioManager).registerAudioPlaybackCallback(callbackCaptor.capture(), any());
        AudioManager.AudioPlaybackCallback capturedCallback = callbackCaptor.getValue();

        // Act: dynamic audio playback starts
        android.media.AudioPlaybackConfiguration mockConfig = mock(android.media.AudioPlaybackConfiguration.class);
        when(mockConfig.isActive()).thenReturn(true);
        List<android.media.AudioPlaybackConfiguration> configs = List.of(mockConfig);

        capturedCallback.onPlaybackConfigChanged(configs);

        // Assert
        assertFalse("Condition should update dynamically on audio playback configuration changes",
                condition.isMet());
    }
}
