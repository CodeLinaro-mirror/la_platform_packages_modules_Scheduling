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

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.RecoverySystem;
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestMode;
import android.scheduling.RebootWindow;
import android.scheduling.UnifiedRebootWindow;

import androidx.test.InstrumentationRegistry;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.dx.mockito.inline.extended.StaticMockitoSession;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.quality.Strictness;

public class RebootSchedulerTest {

    private Context mContext;
    private AlarmManager mAlarmManager;
    private PackageManager mMockPackageManager;

    private StaticMockitoSession mSession;

    private RebootScheduler mRebootScheduler;
    private RebootRequestTracker mRequestTracker;
    private RebootEvaluationCoordinator mRebootCoordinator;
    private LskfPreparationMonitor mMockLskfMonitor;

    @Before
    public void setUp() throws Exception {
        mSession =
                ExtendedMockito.mockitoSession()
                        .mockStatic(RecoverySystem.class)
                        .strictness(Strictness.LENIENT)
                        .startMocking();
        mContext = spy(InstrumentationRegistry.getContext());
        mAlarmManager = spy(mContext.getSystemService(AlarmManager.class));
        mRequestTracker = new RebootRequestTracker();
        mRebootCoordinator = ExtendedMockito.mock(RebootEvaluationCoordinator.class);

        mMockPackageManager = ExtendedMockito.mock(PackageManager.class);
        ExtendedMockito.doReturn(mMockPackageManager).when(mContext).getPackageManager();

        ExtendedMockito.doReturn(mAlarmManager).when(mContext).getSystemService(AlarmManager.class);
        ExtendedMockito.doReturn(android.content.pm.PackageManager.PERMISSION_GRANTED)
                .when(mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.REBOOT);
        mMockLskfMonitor = ExtendedMockito.mock(LskfPreparationMonitor.class);
        mRebootScheduler =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        mRequestTracker,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        ExtendedMockito.doNothing()
                .when(() -> RecoverySystem.prepareForUnattendedUpdate(any(), anyString(), any()));
    }

    @After
    public void tearDown() {
        mSession.finishMocking();
    }

    @Test
    public void scheduleReboot_uidMismatch_throwsSecurityException() throws Exception {
        RebootRequest request = createWindowRequest("com.pkg", 0);
        int callingUid = Binder.getCallingUid();
        ExtendedMockito.doReturn(callingUid + 1)
                .when(mMockPackageManager)
                .getPackageUid(eq("com.pkg"), anyInt());

        assertThrows(SecurityException.class, () -> mRebootScheduler.scheduleReboot(request));
    }

    @Test
    public void scheduleReboot_packageNotFound_throwsSecurityException() throws Exception {
        RebootRequest request = createWindowRequest("com.pkg", 0);
        ExtendedMockito.doThrow(new PackageManager.NameNotFoundException())
                .when(mMockPackageManager)
                .getPackageUid(eq("com.pkg"), anyInt());

        assertThrows(SecurityException.class, () -> mRebootScheduler.scheduleReboot(request));
    }

    @Test
    public void cancelReboot_uidMismatch_throwsSecurityException() throws Exception {
        RebootClientId clientId = createClientId("com.pkg");
        int callingUid = Binder.getCallingUid();
        ExtendedMockito.doReturn(callingUid + 1)
                .when(mMockPackageManager)
                .getPackageUid(eq("com.pkg"), anyInt());

        assertThrows(SecurityException.class, () -> mRebootScheduler.cancelReboot(clientId));
    }

    @Test
    public void cancelReboot_packageNotFound_throwsSecurityException() throws Exception {
        RebootClientId clientId = createClientId("com.pkg");
        ExtendedMockito.doThrow(new PackageManager.NameNotFoundException())
                .when(mMockPackageManager)
                .getPackageUid(eq("com.pkg"), anyInt());

        assertThrows(SecurityException.class, () -> mRebootScheduler.cancelReboot(clientId));
    }

    @Test
    public void enforcePermissionsForRebootScheduling_permissionGranted_doesNotThrow() {
        ExtendedMockito.doReturn(android.content.pm.PackageManager.PERMISSION_GRANTED)
                .when(mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.REBOOT);

        // Should not throw any exception
        mRebootScheduler.enforcePermissionsForRebootScheduling();
    }

    @Test
    public void enforcePermissionsForRebootScheduling_permissionDenied_throwsSecurityException() {
        ExtendedMockito.doReturn(android.content.pm.PackageManager.PERMISSION_DENIED)
                .when(mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.REBOOT);

        assertThrows(
                SecurityException.class,
                () -> mRebootScheduler.enforcePermissionsForRebootScheduling());
    }

    @Test
    public void enforcePermissionsForRebootWindowChange_permissionGranted_doesNotThrow() {
        ExtendedMockito.doReturn(android.content.pm.PackageManager.PERMISSION_GRANTED)
                .when(mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.REBOOT);

        mRebootScheduler.enforcePermissionsForRebootWindowChange();
    }

    @Test
    public void enforcePermissionsForRebootWindowChange_permissionDenied_throwsSecurityException() {
        ExtendedMockito.doReturn(android.content.pm.PackageManager.PERMISSION_DENIED)
                .when(mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.REBOOT);

        assertThrows(
                SecurityException.class,
                () -> mRebootScheduler.enforcePermissionsForRebootWindowChange());
    }

    @Test
    public void enforcePackageValidity_validPackage_doesNotThrow() throws Exception {
        int callingUid = Binder.getCallingUid();
        ExtendedMockito.doReturn(callingUid)
                .when(mMockPackageManager)
                .getPackageUid(eq("com.pkg"), anyInt());

        mRebootScheduler.enforcePackageValidity("com.pkg");
    }

    @Test
    public void enforcePackageValidity_uidMismatch_throwsSecurityException() throws Exception {
        int callingUid = Binder.getCallingUid();
        ExtendedMockito.doReturn(callingUid + 1)
                .when(mMockPackageManager)
                .getPackageUid(eq("com.pkg"), anyInt());

        assertThrows(
                SecurityException.class, () -> mRebootScheduler.enforcePackageValidity("com.pkg"));
    }

    @Test
    public void enforcePackageValidity_packageNotFound_throwsSecurityException() throws Exception {
        ExtendedMockito.doThrow(new PackageManager.NameNotFoundException())
                .when(mMockPackageManager)
                .getPackageUid(eq("com.pkg"), anyInt());

        assertThrows(
                SecurityException.class, () -> mRebootScheduler.enforcePackageValidity("com.pkg"));
    }

    @Test
    public void getUnifiedRebootWindow_returnsCurrentWindow() {
        UnifiedRebootWindow window = mRebootScheduler.getUnifiedRebootWindow();

        assertThat(window).isNotNull();
        assertThat(window.startTimeMinutesOfDay).isEqualTo(2 * 60);
        assertThat(window.endTimeMinutesOfDay).isEqualTo(4 * 60);
    }

    @Test
    public void setUnifiedRebootWindow_updatesWindow() {
        UnifiedRebootWindow newWindow = new UnifiedRebootWindow();
        newWindow.startTimeMinutesOfDay = 3 * 60;
        newWindow.endTimeMinutesOfDay = 5 * 60;

        mRebootScheduler.setUnifiedRebootWindow(newWindow);

        UnifiedRebootWindow updatedWindow = mRebootScheduler.getUnifiedRebootWindow();
        assertThat(updatedWindow.startTimeMinutesOfDay).isEqualTo(3 * 60);
        assertThat(updatedWindow.endTimeMinutesOfDay).isEqualTo(5 * 60);
    }

    @Test
    public void setUnifiedRebootWindow_permissionDenied_throwsSecurityException() {
        ExtendedMockito.doReturn(android.content.pm.PackageManager.PERMISSION_DENIED)
                .when(mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.REBOOT);

        UnifiedRebootWindow window = new UnifiedRebootWindow();
        assertThrows(
                SecurityException.class, () -> mRebootScheduler.setUnifiedRebootWindow(window));
    }

    @Test
    public void scheduleReboot_addsRequestAndSchedulesAlarm() throws Exception {
        RebootRequest request = createWindowRequest("com.pkg", 0);
        mockCallerWithCurrentUid("com.pkg");

        mRebootScheduler.scheduleReboot(request);

        assertThat(request.timestampSeconds).isGreaterThan(0L);
        assertThat(mRequestTracker.getClientRequest(request.clientId)).isEqualTo(request);
        InOrder inOrder = inOrder(mAlarmManager);
        inOrder.verify(mAlarmManager).cancel(any(android.app.PendingIntent.class));
        inOrder.verify(mAlarmManager)
                .setExactAndAllowWhileIdle(
                        eq(AlarmManager.RTC_WAKEUP),
                        anyLong(),
                        any(android.app.PendingIntent.class));
    }

    @Test
    public void scheduleReboot_immediateRequest_addsRequestButDoesNotScheduleAlarm()
            throws Exception {
        RebootRequest request = createImmediateRequest("com.pkg");
        mockCallerWithCurrentUid("com.pkg");

        mRebootScheduler.scheduleReboot(request);

        assertThat(request.timestampSeconds).isGreaterThan(0L);
        assertThat(mRequestTracker.getClientRequest(request.clientId)).isEqualTo(request);
        verify(mAlarmManager, never())
                .setExactAndAllowWhileIdle(
                        anyInt(), anyLong(), any(android.app.PendingIntent.class));
    }

    @Test
    public void scheduleReboot_immediateThenWindowRequest_schedulesAlarm() throws Exception {
        RebootRequest immediateRequest = createImmediateRequest("com.pkg1");
        RebootRequest windowRequest = createWindowRequest("com.pkg2", 0);
        mockCallerWithCurrentUid("com.pkg1");
        mockCallerWithCurrentUid("com.pkg2");

        mRebootScheduler.scheduleReboot(immediateRequest);
        mRebootScheduler.scheduleReboot(windowRequest);

        assertThat(mRequestTracker.getClientRequest(immediateRequest.clientId))
                .isEqualTo(immediateRequest);
        assertThat(mRequestTracker.getClientRequest(windowRequest.clientId))
                .isEqualTo(windowRequest);
        verify(mAlarmManager)
                .setExactAndAllowWhileIdle(
                        eq(AlarmManager.RTC_WAKEUP),
                        anyLong(),
                        any(android.app.PendingIntent.class));
    }

    @Test
    public void scheduleReboot_twoWindowRequests_schedulesAlarmTwice() throws Exception {
        RebootRequest request1 = createWindowRequest("com.pkg1", 0);
        RebootRequest request2 = createWindowRequest("com.pkg1", 432432432);
        mockCallerWithCurrentUid("com.pkg1");

        mRebootScheduler.scheduleReboot(request1);
        mRebootScheduler.scheduleReboot(request2);

        assertThat(mRequestTracker.getClientRequest(createClientId("com.pkg1")))
                .isEqualTo(request2);

        InOrder inOrder = inOrder(mAlarmManager);
        inOrder.verify(mAlarmManager).cancel(any(android.app.PendingIntent.class));
        inOrder.verify(mAlarmManager)
                .setExactAndAllowWhileIdle(
                        eq(AlarmManager.RTC_WAKEUP),
                        anyLong(),
                        any(android.app.PendingIntent.class));
        inOrder.verify(mAlarmManager).cancel(any(android.app.PendingIntent.class));
        inOrder.verify(mAlarmManager)
                .setExactAndAllowWhileIdle(
                        eq(AlarmManager.RTC_WAKEUP),
                        anyLong(),
                        any(android.app.PendingIntent.class));
    }

    @Test
    public void scheduleReboot_onAlarmTriggeredInWindow_launchesCoordinator() throws Exception {
        ArgumentCaptor<BroadcastReceiver> receiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        RebootScheduler allDayScheduler =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(java.time.LocalTime.MIN, java.time.LocalTime.MAX),
                        mRequestTracker,
                        mMockLskfMonitor,
                        mRebootCoordinator);
        verify(mContext, atLeastOnce())
                .registerReceiver(
                        receiverCaptor.capture(),
                        any(android.content.IntentFilter.class),
                        eq(Context.RECEIVER_NOT_EXPORTED));
        RebootRequest request = createWindowRequest("com.pkg", 0);
        mockCallerWithCurrentUid("com.pkg");
        when(mRebootCoordinator.isExecuting()).thenReturn(false);

        allDayScheduler.scheduleReboot(request);
        verify(mAlarmManager)
                .setExactAndAllowWhileIdle(
                        anyInt(), anyLong(), any(android.app.PendingIntent.class));
        receiverCaptor.getValue().onReceive(mContext, new Intent());

        verify(mRebootCoordinator).launch(any());
    }

    @Test
    public void cancelReboot_removesRequestAndCancelsAlarm() throws Exception {
        RebootRequest request = createWindowRequest("com.pkg", 0);
        mockCallerWithCurrentUid("com.pkg");

        mRebootScheduler.scheduleReboot(request);
        mRebootScheduler.cancelReboot(request.clientId);

        assertThat(mRequestTracker.getClientRequest(request.clientId)).isNull();
        InOrder inOrder = inOrder(mAlarmManager);
        inOrder.verify(mAlarmManager).cancel(any(android.app.PendingIntent.class));
        inOrder.verify(mAlarmManager)
                .setExactAndAllowWhileIdle(
                        eq(AlarmManager.RTC_WAKEUP),
                        anyLong(),
                        any(android.app.PendingIntent.class));
        inOrder.verify(mAlarmManager).cancel(any(android.app.PendingIntent.class));
    }

    @Test
    public void cancelReboot_twoWindowRequestsOneCancelled_keepsOtherRequest() throws Exception {
        RebootRequest request1 = createWindowRequest("com.pkg1", 0);
        RebootRequest request2 = createWindowRequest("com.pkg2", 0);
        mockCallerWithCurrentUid("com.pkg1");
        mockCallerWithCurrentUid("com.pkg2");

        mRebootScheduler.scheduleReboot(request1);
        mRebootScheduler.scheduleReboot(request2);
        mRebootScheduler.cancelReboot(request1.clientId);

        assertThat(mRequestTracker.getClientRequest(request1.clientId)).isNull();
        assertThat(mRequestTracker.getClientRequest(request2.clientId)).isEqualTo(request2);
        InOrder inOrder = inOrder(mAlarmManager);
        inOrder.verify(mAlarmManager).cancel(any(android.app.PendingIntent.class));
        inOrder.verify(mAlarmManager)
                .setExactAndAllowWhileIdle(
                        eq(AlarmManager.RTC_WAKEUP),
                        anyLong(),
                        any(android.app.PendingIntent.class));
        inOrder.verify(mAlarmManager).cancel(any(android.app.PendingIntent.class));
        inOrder.verify(mAlarmManager)
                .setExactAndAllowWhileIdle(
                        eq(AlarmManager.RTC_WAKEUP),
                        anyLong(),
                        any(android.app.PendingIntent.class));
        inOrder.verify(mAlarmManager).cancel(any(android.app.PendingIntent.class));
        inOrder.verify(mAlarmManager)
                .setExactAndAllowWhileIdle(
                        eq(AlarmManager.RTC_WAKEUP),
                        anyLong(),
                        any(android.app.PendingIntent.class));
    }

    @Test
    public void onRebootFailed_schedulesNextRebootForNextDay() throws Exception {
        RebootRequest request = createWindowRequest("com.pkg", 0);
        mockCallerWithCurrentUid("com.pkg");

        mRebootScheduler.scheduleReboot(request);
        ArgumentCaptor<Long> timeCaptor = ArgumentCaptor.forClass(Long.class);
        verify(mAlarmManager, atLeastOnce())
                .setExactAndAllowWhileIdle(
                        eq(AlarmManager.RTC_WAKEUP),
                        timeCaptor.capture(),
                        any(PendingIntent.class));
        long firstTime = timeCaptor.getAllValues().get(timeCaptor.getAllValues().size() - 1);
        mRebootScheduler.onRebootFailed(0);

        verify(mAlarmManager, atLeastOnce())
                .setExactAndAllowWhileIdle(
                        eq(AlarmManager.RTC_WAKEUP),
                        timeCaptor.capture(),
                        any(PendingIntent.class));
        long secondTime = timeCaptor.getAllValues().get(timeCaptor.getAllValues().size() - 1);
        assertThat(secondTime).isGreaterThan(firstTime);
    }

    private void mockCallerWithCurrentUid(String packageName) throws Exception {
        int uid = Binder.getCallingUid();
        when(mMockPackageManager.getPackageUid(eq(packageName), anyInt())).thenReturn(uid);
    }

    private static RebootClientId createClientId(String packageName) {
        RebootClientId id = new RebootClientId();
        id.uid = Binder.getCallingUid();
        id.packageName = packageName;
        return id;
    }

    private static RebootRequest createImmediateRequest(String packageName) {
        RebootRequest req = new RebootRequest();
        req.clientId = createClientId(packageName);
        req.mode = RebootRequestMode.IMMEDIATE_WHEN_READY;
        req.timestampSeconds = 1000L;
        req.delaySeconds = 0;
        return req;
    }

    private static RebootRequest createWindowRequest(String packageName, long delaySeconds) {
        RebootRequest req = new RebootRequest();
        req.clientId = createClientId(packageName);
        req.mode = RebootRequestMode.WITHIN_WINDOW;
        req.timestampSeconds = 1000L;
        req.delaySeconds = delaySeconds;
        return req;
    }
}
