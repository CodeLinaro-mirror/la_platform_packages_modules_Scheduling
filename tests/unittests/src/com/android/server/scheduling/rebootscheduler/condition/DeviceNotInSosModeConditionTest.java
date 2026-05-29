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
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.Intent;
import android.telephony.TelephonyManager;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

public class DeviceNotInSosModeConditionTest {

    private Context mContext;
    private TelephonyManager mTelephonyManager;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mTelephonyManager = mock(TelephonyManager.class);
        when(mContext.getSystemService(TelephonyManager.class)).thenReturn(mTelephonyManager);
    }

    @Test
    public void testInitialState_notInSosMode() {
        // Arrange
        when(mTelephonyManager.getEmergencyCallbackMode()).thenReturn(false);

        // Act
        Condition condition = DeviceNotInSosModeCondition.create(mContext);

        // Assert
        assertTrue("Condition should be met initially when not in SOS mode", condition.isMet());
    }

    @Test
    public void testInitialState_inSosMode() {
        // Arrange
        when(mTelephonyManager.getEmergencyCallbackMode()).thenReturn(true);

        // Act
        Condition condition = DeviceNotInSosModeCondition.create(mContext);

        // Assert
        assertFalse("Condition should NOT be met initially when in SOS mode", condition.isMet());
    }

    @Test
    public void testInitialState_nullTelephonyManager() {
        // Arrange
        when(mContext.getSystemService(TelephonyManager.class)).thenReturn(null);

        // Act
        Condition condition = DeviceNotInSosModeCondition.create(mContext);

        // Assert
        assertTrue("Condition defaults to met when TelephonyManager is unavailable",
            condition.isMet());
    }

    @Test
    public void testGetIntentActions() {
        // Arrange
        Condition condition = DeviceNotInSosModeCondition.create(mContext);

        // Act
        List<String> actions = condition.getIntentActions();

        // Assert
        assertEquals(1, actions.size());
        assertTrue(actions.contains(TelephonyManager.ACTION_EMERGENCY_CALLBACK_MODE_CHANGED));
    }

    @Test
    public void testGetId() {
        // Arrange
        Condition condition = DeviceNotInSosModeCondition.create(mContext);

        // Act & Assert
        assertEquals(ConditionRegistry.DEVICE_NOT_IN_SOS_MODE_ID, condition.getId());
    }

    @Test
    public void testUpdateState_EmergencyCallbackModeChanged_toInSos() {
        // Arrange
        when(mTelephonyManager.getEmergencyCallbackMode()).thenReturn(false);
        Condition condition = DeviceNotInSosModeCondition.create(mContext);
        assertTrue(condition.isMet());

        Intent intent = new Intent(TelephonyManager.ACTION_EMERGENCY_CALLBACK_MODE_CHANGED);
        // Phone enters ECM (SOS) mode
        intent.putExtra(TelephonyManager.EXTRA_PHONE_IN_ECM_STATE, true);

        // Act
        condition.updateState(intent);

        // Assert
        assertFalse("Condition state should update to false when broadcast indicates entering ECM mode", condition.isMet());
    }

    @Test
    public void testUpdateState_EmergencyCallbackModeChanged_toNotInSos() {
        // Arrange
        when(mTelephonyManager.getEmergencyCallbackMode()).thenReturn(true);
        Condition condition = DeviceNotInSosModeCondition.create(mContext);
        assertFalse(condition.isMet());

        Intent intent = new Intent(TelephonyManager.ACTION_EMERGENCY_CALLBACK_MODE_CHANGED);
        intent.putExtra(TelephonyManager.EXTRA_PHONE_IN_ECM_STATE, false); // Phone exits ECM mode

        // Act
        condition.updateState(intent);

        // Assert
        assertTrue("Condition state should update to true when broadcast indicates exiting ECM mode", condition.isMet());
    }

    @Test
    public void testUpdateState_unrelatedIntent_ignored() {
        // Arrange
        when(mTelephonyManager.getEmergencyCallbackMode()).thenReturn(false);
        Condition condition = DeviceNotInSosModeCondition.create(mContext);
        assertTrue(condition.isMet());

        Intent unrelatedIntent = new Intent(Intent.ACTION_SCREEN_ON);

        // Act
        condition.updateState(unrelatedIntent);

        // Assert
        assertTrue("An unrelated intent should be ignored and not update the condition state",
            condition.isMet());
    }
}
