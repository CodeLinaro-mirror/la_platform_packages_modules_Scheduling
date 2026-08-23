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
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestMode;
import android.scheduling.RebootWindow;
import android.scheduling.UnifiedRebootWindow;
import android.util.AtomicFile;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.dx.mockito.inline.extended.StaticMockitoSession;
import com.android.modules.utils.BackgroundThread;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.quality.Strictness;

import java.io.File;
import java.io.FileInputStream;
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
        File tempFile = File.createTempFile("scheduler_test", ".pb");
        tempFile.deleteOnExit();
        mDataStore = new RebootSchedulerDataStore(new AtomicFile(tempFile));
        mRequestTracker =
                new RebootRequestTracker(mDataStore, new Handler(mHandlerThread.getLooper()));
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

        UnifiedRebootWindow updatedWindow = mRebootScheduler.getUnifiedRebootWindow();
        assertThat(updatedWindow.startTimeMinutesOfDay).isEqualTo(3 * 60);
        assertThat(updatedWindow.endTimeMinutesOfDay).isEqualTo(5 * 60);
    }

    @Test
    public void testConstructor_withInjectedDataStore_instantiatesCleanly() {
        RebootScheduler scheduler =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        mDataStore,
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
                        mRequestTracker,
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
        File filesDir = InstrumentationRegistry.getInstrumentation().getContext().getFilesDir();
        filesDir.mkdirs();
        File testStateFile = new File(filesDir, "reboot_state_" + System.nanoTime() + ".pb");
        AtomicFile stateFile = new AtomicFile(testStateFile);
        Handler bgHandler = BackgroundThread.getHandler();
        RebootSchedulerDataStore dataStore = new RebootSchedulerDataStore(stateFile);
        RebootRequestTracker requestTracker = new RebootRequestTracker(dataStore, bgHandler);
        RebootScheduler scheduler =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        requestTracker,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        mockCallerWithCurrentUid("com.pkg");
        RebootRequest request = createImmediateRequest("com.pkg");
        scheduler.scheduleReboot(request);

        try {
            waitForBackgroundThread(bgHandler);

            try (FileInputStream fis = stateFile.openRead()) {
                RebootSchedulerStateProto stateProto = RebootSchedulerStateProto.parseFrom(fis);
                assertThat(stateProto.getRequestsCount()).isEqualTo(1);
                assertThat(stateProto.getRequests(0).getClientId().getPackageName())
                        .isEqualTo("com.pkg");
            }
        } finally {
            stateFile.delete();
        }
    }

    @Test
    public void testCancelReboot_SavesStateToDisk() throws Exception {
        File filesDir = InstrumentationRegistry.getInstrumentation().getContext().getFilesDir();
        filesDir.mkdirs();
        File testStateFile = new File(filesDir, "reboot_state_" + System.nanoTime() + ".pb");
        AtomicFile stateFile = new AtomicFile(testStateFile);
        Handler bgHandler = BackgroundThread.getHandler();
        RebootSchedulerDataStore dataStore = new RebootSchedulerDataStore(stateFile);
        RebootRequestTracker requestTracker = new RebootRequestTracker(dataStore, bgHandler);
        RebootScheduler scheduler =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        requestTracker,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        mockCallerWithCurrentUid("com.pkg");
        RebootRequest request = createImmediateRequest("com.pkg");
        scheduler.scheduleReboot(request);

        try {
            waitForBackgroundThread(bgHandler);

            try (FileInputStream fis = stateFile.openRead()) {
                RebootSchedulerStateProto stateProto = RebootSchedulerStateProto.parseFrom(fis);
                assertThat(stateProto.getRequestsCount()).isEqualTo(1);
            }

            scheduler.cancelReboot(request.clientId);

            waitForBackgroundThread(bgHandler);

            try (FileInputStream fis = stateFile.openRead()) {
                RebootSchedulerStateProto stateProto = RebootSchedulerStateProto.parseFrom(fis);
                assertThat(stateProto.getRequestsCount()).isEqualTo(0);
            }
        } finally {
            stateFile.delete();
        }
    }

    @Test
    public void testOnStart_softReboot_hydratesPersistedRequestsAndSchedulesAlarm()
            throws Exception {
        File testStateFile = File.createTempFile("scheduler_hydrate_test", ".pb");
        testStateFile.deleteOnExit();
        AtomicFile stateFile = new AtomicFile(testStateFile);
        Handler bgHandler = BackgroundThread.getHandler();

        RebootSchedulerDataStore dataStore1 = new RebootSchedulerDataStore(stateFile);
        RebootRequestTracker tracker1 = new RebootRequestTracker(dataStore1, bgHandler);
        RebootScheduler scheduler1 =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        tracker1,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        mockCallerWithCurrentUid("com.pkg.window");
        RebootRequest windowReq = createWindowRequest("com.pkg.window", 1000L);
        scheduler1.scheduleReboot(windowReq);
        waitForBackgroundThread(bgHandler);

        AlarmManager freshAlarmManager = spy(mContext.getSystemService(AlarmManager.class));
        ExtendedMockito.doReturn(freshAlarmManager)
                .when(mContext)
                .getSystemService(AlarmManager.class);

        ExtendedMockito.doReturn(true)
                .when(() -> SystemProperties.getBoolean(eq("sys.boot_completed"), anyBoolean()));

        RebootSchedulerDataStore dataStore2 = new RebootSchedulerDataStore(stateFile);
        RebootRequestTracker tracker2 = new RebootRequestTracker(dataStore2, bgHandler);
        RebootScheduler scheduler2 =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        tracker2,
                        mMockLskfMonitor,
                        mRebootCoordinator);
        scheduler2.onStart();
        waitForBackgroundThread(bgHandler);

        assertThat(tracker2.getAllRebootRequests()).containsExactly(windowReq);
        verify(freshAlarmManager, atLeastOnce())
                .setExactAndAllowWhileIdle(
                        eq(AlarmManager.RTC_WAKEUP), anyLong(), any(PendingIntent.class));
        stateFile.delete();
    }

    @Test
    public void testOnStart_persistedImmediateRequests_hydratedWithoutAlarm() throws Exception {
        File testStateFile = File.createTempFile("scheduler_hydrate_imm_test", ".pb");
        testStateFile.deleteOnExit();
        AtomicFile stateFile = new AtomicFile(testStateFile);
        Handler bgHandler = BackgroundThread.getHandler();

        RebootSchedulerDataStore dataStore1 = new RebootSchedulerDataStore(stateFile);
        RebootRequestTracker tracker1 = new RebootRequestTracker(dataStore1, bgHandler);
        RebootScheduler scheduler1 =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        tracker1,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        mockCallerWithCurrentUid("com.pkg.imm");
        RebootRequest immReq = createImmediateRequest("com.pkg.imm");
        scheduler1.scheduleReboot(immReq);
        waitForBackgroundThread(bgHandler);

        AlarmManager freshAlarmManager = spy(mContext.getSystemService(AlarmManager.class));
        ExtendedMockito.doReturn(freshAlarmManager)
                .when(mContext)
                .getSystemService(AlarmManager.class);

        ExtendedMockito.doReturn(true)
                .when(() -> SystemProperties.getBoolean(eq("sys.boot_completed"), anyBoolean()));

        RebootSchedulerDataStore dataStore2 = new RebootSchedulerDataStore(stateFile);
        RebootRequestTracker tracker2 = new RebootRequestTracker(dataStore2, bgHandler);
        RebootScheduler scheduler2 =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        tracker2,
                        mMockLskfMonitor,
                        mRebootCoordinator);
        scheduler2.onStart();
        waitForBackgroundThread(bgHandler);

        assertThat(tracker2.getAllRebootRequests()).containsExactly(immReq);
        verify(freshAlarmManager, never())
                .setExactAndAllowWhileIdle(
                        eq(AlarmManager.RTC_WAKEUP), anyLong(), any(PendingIntent.class));
        stateFile.delete();
    }

    @Test
    public void testOnStart_coldBoot_truncatesRequestsAndDoesNotScheduleAlarm() throws Exception {
        File testStateFile = File.createTempFile("scheduler_cold_boot_test", ".pb");
        testStateFile.deleteOnExit();
        AtomicFile stateFile = new AtomicFile(testStateFile);
        Handler bgHandler = BackgroundThread.getHandler();

        RebootSchedulerDataStore dataStore1 = new RebootSchedulerDataStore(stateFile);
        RebootRequestTracker tracker1 = new RebootRequestTracker(dataStore1, bgHandler);
        RebootScheduler scheduler1 =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        tracker1,
                        mMockLskfMonitor,
                        mRebootCoordinator);

        mockCallerWithCurrentUid("com.pkg.cold");
        RebootRequest windowReq = createWindowRequest("com.pkg.cold", 1000L);
        scheduler1.scheduleReboot(windowReq);
        waitForBackgroundThread(bgHandler);

        AlarmManager freshAlarmManager = spy(mContext.getSystemService(AlarmManager.class));
        ExtendedMockito.doReturn(freshAlarmManager)
                .when(mContext)
                .getSystemService(AlarmManager.class);

        ExtendedMockito.doReturn(false)
                .when(() -> SystemProperties.getBoolean(eq("sys.boot_completed"), anyBoolean()));

        RebootSchedulerDataStore dataStoreColdBoot = new RebootSchedulerDataStore(stateFile);
        RebootRequestTracker trackerColdBoot =
                new RebootRequestTracker(dataStoreColdBoot, bgHandler);
        RebootScheduler schedulerColdBoot =
                new RebootScheduler(
                        mContext,
                        new RebootWindow(
                                java.time.LocalTime.of(2, 0), java.time.LocalTime.of(4, 0)),
                        trackerColdBoot,
                        mMockLskfMonitor,
                        mRebootCoordinator);
        schedulerColdBoot.onStart();
        waitForBackgroundThread(bgHandler);

        assertThat(trackerColdBoot.getAllRebootRequests()).isEmpty();
        verify(freshAlarmManager, never())
                .setExactAndAllowWhileIdle(
                        eq(AlarmManager.RTC_WAKEUP), anyLong(), any(PendingIntent.class));

        waitForBackgroundThread(bgHandler);
        try (FileInputStream fis = stateFile.openRead()) {
            RebootSchedulerStateProto stateProto = RebootSchedulerStateProto.parseFrom(fis);
            assertThat(stateProto.getRequestsCount()).isEqualTo(0);
        }
        stateFile.delete();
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

    private void waitForBackgroundThread(Handler handler) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        handler.post(latch::countDown);
        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
    }
}
