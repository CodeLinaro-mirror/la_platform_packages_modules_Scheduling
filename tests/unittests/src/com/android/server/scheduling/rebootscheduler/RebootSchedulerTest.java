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
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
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
import android.os.Handler;
import android.os.HandlerThread;
import android.os.RecoverySystem;
import android.os.SystemProperties;
import android.scheduling.AidlConverter;
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestMode;
import android.scheduling.RebootWindow;
import android.scheduling.UnifiedRebootWindow;
import android.util.AtomicFile;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.dx.mockito.inline.extended.StaticMockitoSession;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.quality.Strictness;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class RebootSchedulerTest {

    private Context mContext;
    private AlarmManager mAlarmManager;
    private PackageManager mMockPackageManager;

    private StaticMockitoSession mSession;
    private HandlerThread mHandlerThread;

    private RebootScheduler mRebootScheduler;
    private RebootSchedulerDataStore mDataStore;
    private RebootRequestTracker mRequestTracker;
    private RebootEvaluationCoordinator mRebootCoordinator;
    private LskfPreparationMonitor mMockLskfMonitor;

    @Before
    public void setUp() throws Exception {
        mSession =
                ExtendedMockito.mockitoSession()
                        .mockStatic(RecoverySystem.class)
                        .mockStatic(SystemProperties.class)
                        .strictness(Strictness.LENIENT)
                        .startMocking();

        mContext = spy(InstrumentationRegistry.getInstrumentation().getContext());
        mAlarmManager = spy(mContext.getSystemService(AlarmManager.class));
        mHandlerThread = new HandlerThread("RebootSchedulerTest");
        mHandlerThread.start();
        mRebootCoordinator = ExtendedMockito.mock(RebootEvaluationCoordinator.class);

        mMockPackageManager = ExtendedMockito.mock(PackageManager.class);
        ExtendedMockito.doReturn(mMockPackageManager).when(mContext).getPackageManager();

        ExtendedMockito.doReturn(mAlarmManager).when(mContext).getSystemService(AlarmManager.class);
        ExtendedMockito.doReturn(android.content.pm.PackageManager.PERMISSION_GRANTED)
                .when(mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.REBOOT);
        mMockLskfMonitor = ExtendedMockito.mock(LskfPreparationMonitor.class);

        File tempFile = File.createTempFile("scheduler_test", ".pb");
        tempFile.deleteOnExit();
        mDataStore = new RebootSchedulerDataStore(new AtomicFile(tempFile));

        mRebootScheduler =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        mDataStore,
                        new Handler(mHandlerThread.getLooper()),
                        mMockLskfMonitor,
                        mRebootCoordinator);
        mRequestTracker = mRebootScheduler.mRequestTracker;

        mRebootScheduler.onStart();
        waitForBackground();
        clearInvocations(mAlarmManager, mContext);

        ExtendedMockito.doNothing()
                .when(() -> RecoverySystem.prepareForUnattendedUpdate(any(), anyString(), any()));
    }

    @After
    public void tearDown() {
        if (mHandlerThread != null) {
            mHandlerThread.quitSafely();
        }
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
        waitForBackground();

        UnifiedRebootWindow updatedWindow = mRebootScheduler.getUnifiedRebootWindow();
        assertThat(updatedWindow.startTimeMinutesOfDay).isEqualTo(3 * 60);
        assertThat(updatedWindow.endTimeMinutesOfDay).isEqualTo(5 * 60);
    }

    @Test
    public void testConstructor_instantiatesCleanly() {
        RebootScheduler scheduler =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        mDataStore,
                        new Handler(mHandlerThread.getLooper()),
                        mMockLskfMonitor,
                        mRebootCoordinator);

        assertThat(scheduler.getUnifiedRebootWindow()).isNotNull();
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
    public void setUnifiedRebootWindow_invalidMinutesOfDay_doesNotUpdateWindow() {
        ExtendedMockito.doReturn(android.content.pm.PackageManager.PERMISSION_GRANTED)
                .when(mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.REBOOT);

        UnifiedRebootWindow invalidWindow = new UnifiedRebootWindow();
        invalidWindow.startTimeMinutesOfDay = 3000;
        invalidWindow.endTimeMinutesOfDay = 60;

        mRebootScheduler.setUnifiedRebootWindow(invalidWindow);
        waitForBackground();

        UnifiedRebootWindow currentWindow = mRebootScheduler.getUnifiedRebootWindow();
        assertThat(currentWindow.startTimeMinutesOfDay).isEqualTo(2 * 60);
        assertThat(currentWindow.endTimeMinutesOfDay).isEqualTo(4 * 60);
    }

    @Test
    public void aidlConverter_toRebootWindow_invalidMinutesOfDay_throwsIllegalArgumentException() {
        UnifiedRebootWindow invalidWindow = new UnifiedRebootWindow();
        invalidWindow.startTimeMinutesOfDay = 3000;
        invalidWindow.endTimeMinutesOfDay = 60;

        assertThrows(
                IllegalArgumentException.class, () -> AidlConverter.toRebootWindow(invalidWindow));
    }

    @Test
    public void aidlConverter_toRebootWindow_validWindow_convertsSuccessfully() {
        UnifiedRebootWindow aidlWindow = new UnifiedRebootWindow();
        aidlWindow.startTimeMinutesOfDay = 3 * 60 + 30;
        aidlWindow.endTimeMinutesOfDay = 5 * 60 + 45;

        RebootWindow window = AidlConverter.toRebootWindow(aidlWindow);

        assertThat(window).isNotNull();
        assertThat(window.getStartTime()).isEqualTo(java.time.LocalTime.of(3, 30));
        assertThat(window.getEndTime()).isEqualTo(java.time.LocalTime.of(5, 45));
    }

    @Test
    public void testSetUnifiedRebootWindow_persistenceFailure_doesNotUpdateInMemoryWindow()
            throws Exception {
        ExtendedMockito.doReturn(android.content.pm.PackageManager.PERMISSION_GRANTED)
                .when(mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.REBOOT);

        Handler bgHandler = new Handler(mHandlerThread.getLooper());
        File testStateFile = File.createTempFile("fail_persist_test", ".pb");
        testStateFile.deleteOnExit();
        AtomicFile stateFile = new AtomicFile(testStateFile);

        RebootSchedulerDataStore realDataStore = new RebootSchedulerDataStore(stateFile);
        RebootSchedulerDataStore spyDataStore = spy(realDataStore);
        doThrow(new IOException("Simulated disk write failure"))
                .when(spyDataStore)
                .updateUnifiedRebootWindowSync(any());

        RebootWindow defaultWindow =
                new RebootWindow(java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0));
        RebootScheduler scheduler =
                new RebootScheduler(
                        mContext,
                        defaultWindow,
                        spyDataStore,
                        bgHandler,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        UnifiedRebootWindow aidlCustomWindow = new UnifiedRebootWindow();
        aidlCustomWindow.startTimeMinutesOfDay = 5 * 60;
        aidlCustomWindow.endTimeMinutesOfDay = 7 * 60;

        scheduler.setUnifiedRebootWindow(aidlCustomWindow);
        waitForBackground();

        UnifiedRebootWindow currentWindow = scheduler.getUnifiedRebootWindow();
        assertThat(currentWindow.startTimeMinutesOfDay).isEqualTo(2 * 60);
        assertThat(currentWindow.endTimeMinutesOfDay).isEqualTo(4 * 60);
    }

    @Test
    public void scheduleReboot_addsRequestAndSchedulesAlarm() throws Exception {
        RebootRequest request = createWindowRequest("com.pkg", 0);
        mockCallerWithCurrentUid("com.pkg");

        scheduleReboot(request);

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

        scheduleReboot(request);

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

        scheduleReboot(immediateRequest);
        scheduleReboot(windowRequest);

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

        scheduleReboot(request1);
        scheduleReboot(request2);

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
                        mDataStore,
                        new Handler(mHandlerThread.getLooper()),
                        mMockLskfMonitor,
                        mRebootCoordinator);
        allDayScheduler.onStart();
        waitForBackground();
        verify(mContext, atLeastOnce())
                .registerReceiver(
                        receiverCaptor.capture(),
                        any(android.content.IntentFilter.class),
                        eq(Context.RECEIVER_NOT_EXPORTED));
        RebootRequest request = createWindowRequest("com.pkg", 0);
        mockCallerWithCurrentUid("com.pkg");
        when(mRebootCoordinator.isExecuting()).thenReturn(false);

        scheduleReboot(allDayScheduler, request);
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

        scheduleReboot(request);
        cancelReboot(request.clientId);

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

        scheduleReboot(request1);
        scheduleReboot(request2);
        cancelReboot(request1.clientId);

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

        scheduleReboot(request);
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

    @Test
    public void getScheduledReboot_uidMismatch_throwsSecurityException() throws Exception {
        RebootClientId clientId = createClientId("com.pkg");
        int callingUid = Binder.getCallingUid();
        ExtendedMockito.doReturn(callingUid + 1)
                .when(mMockPackageManager)
                .getPackageUid(eq("com.pkg"), anyInt());

        assertThrows(SecurityException.class, () -> mRebootScheduler.getScheduledReboot(clientId));
    }

    @Test
    public void getScheduledReboot_packageNotFound_throwsSecurityException() throws Exception {
        RebootClientId clientId = createClientId("com.pkg");
        ExtendedMockito.doThrow(new PackageManager.NameNotFoundException())
                .when(mMockPackageManager)
                .getPackageUid(eq("com.pkg"), anyInt());

        assertThrows(SecurityException.class, () -> mRebootScheduler.getScheduledReboot(clientId));
    }

    @Test
    public void getScheduledReboot_permissionDenied_throwsSecurityException() throws Exception {
        ExtendedMockito.doReturn(android.content.pm.PackageManager.PERMISSION_DENIED)
                .when(mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.REBOOT);

        RebootClientId clientId = createClientId("com.pkg");
        assertThrows(SecurityException.class, () -> mRebootScheduler.getScheduledReboot(clientId));
    }

    @Test
    public void getScheduledReboot_returnsScheduledRequest() throws Exception {
        RebootRequest request = createWindowRequest("com.pkg", 0);
        mockCallerWithCurrentUid("com.pkg");

        scheduleReboot(request);
        RebootRequest scheduledRequest = mRebootScheduler.getScheduledReboot(request.clientId);

        assertThat(scheduledRequest).isEqualTo(request);
    }

    @Test
    public void getScheduledReboot_noScheduledRequest_returnsNull() throws Exception {
        RebootClientId clientId = createClientId("com.pkg");
        mockCallerWithCurrentUid("com.pkg");

        RebootRequest scheduledRequest = mRebootScheduler.getScheduledReboot(clientId);

        assertThat(scheduledRequest).isNull();
    }

    @Test
    public void getScheduledReboot_otherClientScheduled_returnsNullForCurrent() throws Exception {
        RebootRequest request1 = createWindowRequest("com.pkg1", 0);
        RebootClientId clientId2 = createClientId("com.pkg2");
        mockCallerWithCurrentUid("com.pkg1");
        mockCallerWithCurrentUid("com.pkg2");

        mRebootScheduler.scheduleReboot(request1);
        RebootRequest scheduledRequest = mRebootScheduler.getScheduledReboot(clientId2);

        assertThat(scheduledRequest).isNull();
    }

    @Test
    public void testScheduleReboot_SavesStateToDisk() throws Exception {
        mockCallerWithCurrentUid("com.pkg");
        RebootRequest request = createImmediateRequest("com.pkg");

        scheduleReboot(request);

        List<RebootRequest> persisted = mDataStore.readRebootRequestsSync();
        assertThat(persisted).containsExactly(request);
    }

    @Test
    public void testCancelReboot_SavesStateToDisk() throws Exception {
        mockCallerWithCurrentUid("com.pkg");
        RebootRequest request = createImmediateRequest("com.pkg");
        scheduleReboot(request);
        List<RebootRequest> persistedBefore = mDataStore.readRebootRequestsSync();
        assertThat(persistedBefore).containsExactly(request);

        cancelReboot(request.clientId);

        List<RebootRequest> persistedAfter = mDataStore.readRebootRequestsSync();
        assertThat(persistedAfter).isEmpty();
    }

    @Test
    public void testSetUnifiedRebootWindow_savesStateToDisk() throws Exception {
        ExtendedMockito.doReturn(android.content.pm.PackageManager.PERMISSION_GRANTED)
                .when(mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.REBOOT);

        UnifiedRebootWindow aidlCustomWindow = new UnifiedRebootWindow();
        aidlCustomWindow.startTimeMinutesOfDay = 5 * 60 + 15;
        aidlCustomWindow.endTimeMinutesOfDay = 8 * 60 + 45;

        mRebootScheduler.setUnifiedRebootWindow(aidlCustomWindow);
        waitForBackground();

        RebootWindow persisted = mDataStore.readUnifiedRebootWindowSync();
        assertThat(persisted).isNotNull();
        assertThat(persisted.getStartTime().getHour()).isEqualTo(5);
        assertThat(persisted.getStartTime().getMinute()).isEqualTo(15);
        assertThat(persisted.getEndTime().getHour()).isEqualTo(8);
        assertThat(persisted.getEndTime().getMinute()).isEqualTo(45);
    }

    @Test
    public void testOnStart_softReboot_hydratesPersistedRequestsAndSchedulesAlarm()
            throws Exception {
        File testStateFile = File.createTempFile("scheduler_hydrate_test", ".pb");
        testStateFile.deleteOnExit();
        RebootSchedulerDataStore dataStore =
                new RebootSchedulerDataStore(new AtomicFile(testStateFile));
        Handler bgHandler = new Handler(mHandlerThread.getLooper());

        RebootScheduler scheduler1 =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        dataStore,
                        bgHandler,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        mockCallerWithCurrentUid("com.pkg.window");
        RebootRequest windowReq = createWindowRequest("com.pkg.window", 1000L);
        scheduleReboot(scheduler1, windowReq);

        AlarmManager freshAlarmManager = spy(mContext.getSystemService(AlarmManager.class));
        ExtendedMockito.doReturn(freshAlarmManager)
                .when(mContext)
                .getSystemService(AlarmManager.class);

        ExtendedMockito.doReturn(true)
                .when(() -> SystemProperties.getBoolean(eq("sys.boot_completed"), anyBoolean()));

        RebootScheduler scheduler2 =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        dataStore,
                        bgHandler,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        try {
            scheduler2.onStart();
            waitForBackground();

            assertThat(scheduler2.mRequestTracker.getAllRebootRequests())
                    .containsExactly(windowReq);
            verify(freshAlarmManager, atLeastOnce())
                    .setExactAndAllowWhileIdle(
                            eq(AlarmManager.RTC_WAKEUP), anyLong(), any(PendingIntent.class));
        } finally {
            testStateFile.delete();
        }
    }

    @Test
    public void testOnStart_persistedImmediateRequests_hydratedWithoutAlarm() throws Exception {
        File testStateFile = File.createTempFile("scheduler_hydrate_imm_test", ".pb");
        testStateFile.deleteOnExit();
        RebootSchedulerDataStore dataStore =
                new RebootSchedulerDataStore(new AtomicFile(testStateFile));
        Handler bgHandler = new Handler(mHandlerThread.getLooper());

        RebootScheduler scheduler1 =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        dataStore,
                        bgHandler,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        mockCallerWithCurrentUid("com.pkg.imm");
        RebootRequest immReq = createImmediateRequest("com.pkg.imm");
        scheduleReboot(scheduler1, immReq);

        AlarmManager freshAlarmManager = spy(mContext.getSystemService(AlarmManager.class));
        ExtendedMockito.doReturn(freshAlarmManager)
                .when(mContext)
                .getSystemService(AlarmManager.class);

        ExtendedMockito.doReturn(true)
                .when(() -> SystemProperties.getBoolean(eq("sys.boot_completed"), anyBoolean()));

        RebootScheduler scheduler2 =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        dataStore,
                        bgHandler,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        try {
            scheduler2.onStart();
            waitForBackground();

            assertThat(scheduler2.mRequestTracker.getAllRebootRequests()).containsExactly(immReq);
            verify(freshAlarmManager, never())
                    .setExactAndAllowWhileIdle(
                            eq(AlarmManager.RTC_WAKEUP), anyLong(), any(PendingIntent.class));
        } finally {
            testStateFile.delete();
        }
    }

    @Test
    public void testOnStart_coldBoot_truncatesRequestsAndDoesNotScheduleAlarm() throws Exception {
        File testStateFile = File.createTempFile("scheduler_cold_boot_test", ".pb");
        testStateFile.deleteOnExit();
        RebootSchedulerDataStore dataStore =
                new RebootSchedulerDataStore(new AtomicFile(testStateFile));
        Handler bgHandler = new Handler(mHandlerThread.getLooper());

        RebootScheduler scheduler1 =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        dataStore,
                        bgHandler,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        mockCallerWithCurrentUid("com.pkg.cold");
        RebootRequest windowReq = createWindowRequest("com.pkg.cold", 1000L);
        scheduleReboot(scheduler1, windowReq);

        AlarmManager freshAlarmManager = spy(mContext.getSystemService(AlarmManager.class));
        ExtendedMockito.doReturn(freshAlarmManager)
                .when(mContext)
                .getSystemService(AlarmManager.class);

        ExtendedMockito.doReturn(false)
                .when(() -> SystemProperties.getBoolean(eq("sys.boot_completed"), anyBoolean()));

        RebootScheduler schedulerColdBoot =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        dataStore,
                        bgHandler,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        try {
            schedulerColdBoot.onStart();
            waitForBackground();

            assertThat(schedulerColdBoot.mRequestTracker.getAllRebootRequests()).isEmpty();
            verify(freshAlarmManager, never())
                    .setExactAndAllowWhileIdle(
                            eq(AlarmManager.RTC_WAKEUP), anyLong(), any(PendingIntent.class));

            assertThat(dataStore.readRebootRequestsSync()).isEmpty();
        } finally {
            testStateFile.delete();
        }
    }

    @Test
    public void testOnStart_persistedUnifiedRebootWindow_hydratesRebootWindowOnSoftReboot()
            throws Exception {
        File testStateFile = File.createTempFile("scheduler_hydrate_window_soft", ".pb");
        testStateFile.deleteOnExit();
        RebootSchedulerDataStore dataStore =
                new RebootSchedulerDataStore(new AtomicFile(testStateFile));
        Handler bgHandler = new Handler(mHandlerThread.getLooper());

        RebootWindow customWindow =
                new RebootWindow(java.time.LocalTime.of(5, 15), java.time.LocalTime.of(8, 45));
        dataStore.updateUnifiedRebootWindowSync(customWindow);

        ExtendedMockito.doReturn(true)
                .when(() -> SystemProperties.getBoolean(eq("sys.boot_completed"), anyBoolean()));

        RebootScheduler scheduler =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        dataStore,
                        bgHandler,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        try {
            scheduler.onStart();
            waitForBackground();

            UnifiedRebootWindow restoredWindow = scheduler.getUnifiedRebootWindow();
            assertThat(restoredWindow).isNotNull();
            assertThat(restoredWindow.startTimeMinutesOfDay).isEqualTo(5 * 60 + 15);
            assertThat(restoredWindow.endTimeMinutesOfDay).isEqualTo(8 * 60 + 45);
        } finally {
            testStateFile.delete();
        }
    }

    @Test
    public void testOnStart_persistedUnifiedRebootWindow_hydratesRebootWindowOnColdBoot()
            throws Exception {
        File testStateFile = File.createTempFile("scheduler_hydrate_window_cold", ".pb");
        testStateFile.deleteOnExit();
        RebootSchedulerDataStore dataStore =
                new RebootSchedulerDataStore(new AtomicFile(testStateFile));
        Handler bgHandler = new Handler(mHandlerThread.getLooper());

        RebootWindow customWindow =
                new RebootWindow(java.time.LocalTime.of(6, 30), java.time.LocalTime.of(9, 15));
        dataStore.updateUnifiedRebootWindowSync(customWindow);

        ExtendedMockito.doReturn(false)
                .when(() -> SystemProperties.getBoolean(eq("sys.boot_completed"), anyBoolean()));

        RebootScheduler scheduler =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        dataStore,
                        bgHandler,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        try {
            scheduler.onStart();
            waitForBackground();

            UnifiedRebootWindow restoredWindow = scheduler.getUnifiedRebootWindow();
            RebootWindow persistedWindow = dataStore.readUnifiedRebootWindowSync();
            assertThat(restoredWindow).isNotNull();
            assertThat(restoredWindow.startTimeMinutesOfDay).isEqualTo(6 * 60 + 30);
            assertThat(restoredWindow.endTimeMinutesOfDay).isEqualTo(9 * 60 + 15);
            assertThat(persistedWindow).isNotNull();
            assertThat(persistedWindow.getStartTime()).isEqualTo(customWindow.getStartTime());
            assertThat(persistedWindow.getEndTime()).isEqualTo(customWindow.getEndTime());
        } finally {
            testStateFile.delete();
        }
    }

    @Test
    public void testOnStart_noPersistedUnifiedRebootWindow_preservesDefaultRebootWindow()
            throws Exception {
        File testStateFile = File.createTempFile("scheduler_no_window_test", ".pb");
        testStateFile.deleteOnExit();
        RebootSchedulerDataStore dataStore =
                new RebootSchedulerDataStore(new AtomicFile(testStateFile));
        Handler bgHandler = new Handler(mHandlerThread.getLooper());

        RebootScheduler scheduler =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        dataStore,
                        bgHandler,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        try {
            scheduler.onStart();
            waitForBackground();

            UnifiedRebootWindow window = scheduler.getUnifiedRebootWindow();
            assertThat(window).isNotNull();
            assertThat(window.startTimeMinutesOfDay).isEqualTo(2 * 60);
            assertThat(window.endTimeMinutesOfDay).isEqualTo(4 * 60);
        } finally {
            testStateFile.delete();
        }
    }

    private void waitForBackground() {
        if (mHandlerThread == null) return;
        Handler handler = new Handler(mHandlerThread.getLooper());
        CountDownLatch latch = new CountDownLatch(1);
        handler.post(latch::countDown);
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void scheduleReboot(RebootScheduler scheduler, RebootRequest request) throws Exception {
        scheduler.scheduleReboot(request);
        waitForBackground();
    }

    private void scheduleReboot(RebootRequest request) throws Exception {
        scheduleReboot(mRebootScheduler, request);
    }

    private void cancelReboot(RebootClientId clientId) throws Exception {
        mRebootScheduler.cancelReboot(clientId);
        waitForBackground();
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
