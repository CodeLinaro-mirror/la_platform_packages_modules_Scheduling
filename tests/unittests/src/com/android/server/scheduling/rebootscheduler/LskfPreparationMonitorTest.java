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

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.RecoverySystem;
import android.os.UserHandle;
import android.os.UserManager;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.dx.mockito.inline.extended.StaticMockitoSession;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.quality.Strictness;

public class LskfPreparationMonitorTest {
    private StaticMockitoSession mSession;

    private Context mContext;
    private Context mSystemUserContext;
    private Context mCurrentUserContext;

    private KeyguardManager mKeyguardManager;
    private LskfPreparationMonitor mMonitor;

    private static final int SYSTEM_USER_ID = UserHandle.SYSTEM.getIdentifier();
    private static final int CURRENT_USER_ID = 10;

    @Before
    public void setUp() throws Exception {
        mSession =
                ExtendedMockito.mockitoSession()
                        .mockStatic(ActivityManager.class)
                        .mockStatic(UserManager.class)
                        .mockStatic(RecoverySystem.class)
                        .strictness(Strictness.LENIENT)
                        .startMocking();

        mContext = mock(Context.class);
        mSystemUserContext = mock(Context.class);
        mCurrentUserContext = mock(Context.class);
        mKeyguardManager = mock(KeyguardManager.class);

        ExtendedMockito.doReturn(mSystemUserContext)
                .when(mContext)
                .createContextAsUser(eq(UserHandle.of(SYSTEM_USER_ID)), anyInt());
        ExtendedMockito.doReturn(mCurrentUserContext)
                .when(mContext)
                .createContextAsUser(eq(UserHandle.of(CURRENT_USER_ID)), anyInt());

        ExtendedMockito.doReturn(mKeyguardManager)
                .when(mSystemUserContext)
                .getSystemService(KeyguardManager.class);
        ExtendedMockito.doReturn(mKeyguardManager)
                .when(mCurrentUserContext)
                .getSystemService(KeyguardManager.class);

        ExtendedMockito.doReturn(UserHandle.of(SYSTEM_USER_ID)).when(mSystemUserContext).getUser();
        ExtendedMockito.doReturn(UserHandle.of(CURRENT_USER_ID))
                .when(mCurrentUserContext)
                .getUser();

        ExtendedMockito.doReturn(CURRENT_USER_ID).when(ActivityManager::getCurrentUser);
        ExtendedMockito.doReturn(false).when(UserManager::isHeadlessSystemUserMode);
        ExtendedMockito.doNothing()
                .when(() -> RecoverySystem.prepareForUnattendedUpdate(any(), anyString(), any()));

        mMonitor = new LskfPreparationMonitor(mContext);
    }

    @After
    public void tearDown() {
        mSession.finishMocking();
    }

    @Test
    public void isResumeOnRebootNecessary_notHeadless_bothSecure_returnsTrue() {
        ExtendedMockito.doReturn(true).when(mKeyguardManager).isDeviceSecure();

        assertThat(mMonitor.isResumeOnRebootNecessary()).isTrue();
    }

    @Test
    public void isResumeOnRebootNecessary_notHeadless_noneSecure_returnsFalse() {
        ExtendedMockito.doReturn(false).when(mKeyguardManager).isDeviceSecure();

        assertThat(mMonitor.isResumeOnRebootNecessary()).isFalse();
    }

    @Test
    public void isResumeOnRebootNecessary_headless_currentSecure_returnsTrue() {
        ExtendedMockito.doReturn(true).when(UserManager::isHeadlessSystemUserMode);
        ExtendedMockito.doReturn(true).when(mKeyguardManager).isDeviceSecure();

        assertThat(mMonitor.isResumeOnRebootNecessary()).isTrue();
    }

    @Test
    public void isResumeOnRebootNecessary_headless_currentNotSecure_returnsFalse() {
        ExtendedMockito.doReturn(true).when(UserManager::isHeadlessSystemUserMode);
        ExtendedMockito.doReturn(false).when(mKeyguardManager).isDeviceSecure();

        assertThat(mMonitor.isResumeOnRebootNecessary()).isFalse();
    }

    @Test
    public void launchPreparationIfNeeded_notSecure_doesNotCallRecoverySystem() throws Exception {
        ExtendedMockito.doReturn(false).when(mKeyguardManager).isDeviceSecure();

        mMonitor.launchPreparationIfNeeded();

        ExtendedMockito.verify(
                () -> RecoverySystem.prepareForUnattendedUpdate(any(), anyString(), any()),
                never());
        verify(mContext, times(2)).registerReceiverForAllUsers(any(), any(), any(), any());
    }

    @Test
    public void launchPreparationIfNeeded_secure_callsRecoverySystemAndSubscribesToUnlock()
            throws Exception {
        ExtendedMockito.doReturn(true).when(mKeyguardManager).isDeviceSecure();

        mMonitor.launchPreparationIfNeeded();

        ExtendedMockito.verify(
                () -> RecoverySystem.prepareForUnattendedUpdate(mCurrentUserContext, "", null));
        ArgumentCaptor<IntentFilter> filterCaptor = ArgumentCaptor.forClass(IntentFilter.class);
        verify(mContext)
                .registerReceiverForAllUsers(
                        any(BroadcastReceiver.class), filterCaptor.capture(), any(), any());
        assertThat(filterCaptor.getAllValues()).hasSize(1);
        assertThat(filterCaptor.getValue().hasAction(Intent.ACTION_USER_PRESENT)).isTrue();
    }

    @Test
    public void isLsfkPrepared_notHeadless_bothPrepared_returnsTrue() throws Exception {
        ExtendedMockito.doReturn(true).when(mKeyguardManager).isDeviceSecure();

        mMonitor.launchPreparationIfNeeded();
        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        verify(mContext).registerReceiverForAllUsers(receiverCaptor.capture(), any(), any(), any());
        BroadcastReceiver userPresentReceiver = receiverCaptor.getValue();
        userPresentReceiver.onReceive(mContext, new Intent(Intent.ACTION_USER_PRESENT));
        ExtendedMockito.doReturn(SYSTEM_USER_ID).when(ActivityManager::getCurrentUser);
        userPresentReceiver.onReceive(mContext, new Intent(Intent.ACTION_USER_PRESENT));

        assertThat(mMonitor.isLsfkPrepared()).isTrue();
    }

    @Test
    public void isLsfkPrepared_headless_currentPrepared_returnsTrue() throws Exception {
        ExtendedMockito.doReturn(true).when(UserManager::isHeadlessSystemUserMode);
        ExtendedMockito.doReturn(true).when(mKeyguardManager).isDeviceSecure();

        mMonitor.launchPreparationIfNeeded();
        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        verify(mContext).registerReceiverForAllUsers(receiverCaptor.capture(), any(), any(), any());
        BroadcastReceiver userPresentReceiver = receiverCaptor.getValue();
        userPresentReceiver.onReceive(mContext, new Intent(Intent.ACTION_USER_PRESENT));

        assertThat(mMonitor.isLsfkPrepared()).isTrue();
    }

    @Test
    public void isLsfkPrepared_notHeadless_systemUser_prepared_returnsTrue() throws Exception {
        ExtendedMockito.doReturn(SYSTEM_USER_ID).when(ActivityManager::getCurrentUser);
        ExtendedMockito.doReturn(true).when(mKeyguardManager).isDeviceSecure();

        mMonitor.launchPreparationIfNeeded();
        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        verify(mContext).registerReceiverForAllUsers(receiverCaptor.capture(), any(), any(), any());
        BroadcastReceiver userPresentReceiver = receiverCaptor.getValue();
        userPresentReceiver.onReceive(mContext, new Intent(Intent.ACTION_USER_PRESENT));

        assertThat(mMonitor.isLsfkPrepared()).isTrue();
    }
}
