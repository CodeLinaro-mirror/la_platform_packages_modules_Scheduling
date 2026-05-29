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

public class DeviceNotInCallConditionTest {

    private Context mContext;
    private TelephonyManager mTelephonyManager;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mTelephonyManager = mock(TelephonyManager.class);
        when(mContext.getSystemService(TelephonyManager.class)).thenReturn(mTelephonyManager);
    }

    @Test
    public void testInitialState_notInCall() {
        // Arrange
        when(mTelephonyManager.getCallState()).thenReturn(TelephonyManager.CALL_STATE_IDLE);

        // Act
        Condition condition = DeviceNotInCallCondition.create(mContext);

        // Assert
        assertTrue("Condition should be met initially when device is not in call", condition.isMet());
    }

    @Test
    public void testInitialState_inCall_Ringing() {
        // Arrange
        when(mTelephonyManager.getCallState()).thenReturn(TelephonyManager.CALL_STATE_RINGING);

        // Act
        Condition condition = DeviceNotInCallCondition.create(mContext);

        // Assert
        assertFalse("Condition should NOT be met initially when ringing", condition.isMet());
    }

    @Test
    public void testInitialState_inCall_Offhook() {
        // Arrange
        when(mTelephonyManager.getCallState()).thenReturn(TelephonyManager.CALL_STATE_OFFHOOK);

        // Act
        Condition condition = DeviceNotInCallCondition.create(mContext);

        // Assert
        assertFalse("Condition should NOT be met initially when offhook/active call", condition.isMet());
    }

    @Test
    public void testInitialState_nullTelephonyManager() {
        // Arrange
        when(mContext.getSystemService(TelephonyManager.class)).thenReturn(null);

        // Act
        Condition condition = DeviceNotInCallCondition.create(mContext);

        // Assert
        assertTrue(
            "Condition should default to met when TelephonyManager is unavailable",
            condition.isMet());
    }

    @Test
    public void testGetIntentActions() {
        // Arrange
        Condition condition = DeviceNotInCallCondition.create(mContext);

        // Act
        List<String> actions = condition.getIntentActions();

        // Assert
        assertEquals(1, actions.size());
        assertTrue(actions.contains(TelephonyManager.ACTION_PHONE_STATE_CHANGED));
    }

    @Test
    public void testGetId() {
        // Arrange
        Condition condition = DeviceNotInCallCondition.create(mContext);

        // Act & Assert
        assertEquals(ConditionRegistry.DEVICE_NOT_IN_CALL_ID, condition.getId());
    }

    @Test
    public void testUpdateState_PhoneStateChanged_toOffhook() {
        // Arrange
        when(mTelephonyManager.getCallState()).thenReturn(TelephonyManager.CALL_STATE_IDLE);
        Condition condition = DeviceNotInCallCondition.create(mContext);
        assertTrue(condition.isMet());

        Intent intent = new Intent(TelephonyManager.ACTION_PHONE_STATE_CHANGED);
        intent.putExtra(TelephonyManager.EXTRA_STATE, TelephonyManager.EXTRA_STATE_OFFHOOK);

        // Act
        condition.updateState(intent);

        // Assert
        assertFalse("Condition state should update to false when broadcast indicates call is offhook",
            condition.isMet());
    }

    @Test
    public void testUpdateState_PhoneStateChanged_toIdle() {
        // Arrange
        when(mTelephonyManager.getCallState()).thenReturn(TelephonyManager.CALL_STATE_OFFHOOK);
        Condition condition = DeviceNotInCallCondition.create(mContext);
        assertFalse(condition.isMet());

        Intent intent = new Intent(TelephonyManager.ACTION_PHONE_STATE_CHANGED);
        intent.putExtra(TelephonyManager.EXTRA_STATE, TelephonyManager.EXTRA_STATE_IDLE);

        // Act
        condition.updateState(intent);

        // Assert
        assertTrue(
            "Condition state should update to true when broadcast indicates state becomes idle",
            condition.isMet());
    }

    @Test
    public void testUpdateState_unrelatedIntent_ignored() {
        // Arrange
        when(mTelephonyManager.getCallState()).thenReturn(TelephonyManager.CALL_STATE_IDLE);
        Condition condition = DeviceNotInCallCondition.create(mContext);
        assertTrue(condition.isMet());

        Intent unrelatedIntent = new Intent(Intent.ACTION_SCREEN_ON);

        // Act
        condition.updateState(unrelatedIntent);

        // Assert
        assertTrue("An unrelated intent should be ignored and not update internal state",
            condition.isMet());
    }
}
