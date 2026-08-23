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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.os.Handler;
import android.os.PowerManager;
import android.os.RecoverySystem;
import android.scheduling.IRebootSchedulerListener;
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestMechanism;
import android.telephony.TelephonyManager;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.dx.mockito.inline.extended.StaticMockitoSession;
import com.android.server.scheduling.rebootscheduler.connection.OneShotServiceCall;
import com.android.server.scheduling.rebootscheduler.connection.RebootListenerCallsFactory.PreparedRebootResult;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;
import org.mockito.quality.Strictness;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.Queue;

public class RebootEvaluationCoordinatorTest {

    private RebootEvaluationCoordinator.Injector mMockInjector;
    private LskfPreparationMonitor mMockLskfPreparationMonitor;
    private RebootEvaluationCoordinator.Callback mMockCallback;
    private TelephonyManager mMockTelephonyManager;

    private RebootEvaluationCoordinator mCoordinator;
    private StaticMockitoSession mSession;
    private Handler mMockHandler;
    private PowerManager.WakeLock mMockWakeLock;

    private static final long WAKE_LOCK_TIMEOUT = 12345L;

    @Before
    public void setUp() {
        mSession =
                ExtendedMockito.mockitoSession()
                        .mockStatic(RecoverySystem.class)
                        .strictness(Strictness.LENIENT)
                        .startMocking();
        mMockInjector = mock(RebootEvaluationCoordinator.Injector.class);
        mMockCallback = mock(RebootEvaluationCoordinator.Callback.class);

        mMockLskfPreparationMonitor = mock(LskfPreparationMonitor.class);
        when(mMockLskfPreparationMonitor.isResumeOnRebootNecessary()).thenReturn(true);
        when(mMockLskfPreparationMonitor.isLsfkPrepared()).thenReturn(true);

        mMockWakeLock = mock(PowerManager.WakeLock.class);
        when(mMockInjector.createWakeLock()).thenReturn(mMockWakeLock);
        when(mMockInjector.getWakeLockTimeoutMillis()).thenReturn(WAKE_LOCK_TIMEOUT);
        when(mMockInjector.getLsfkMonitor()).thenReturn(mMockLskfPreparationMonitor);

        mMockTelephonyManager = mock(TelephonyManager.class);
        when(mMockTelephonyManager.prepareForUnattendedReboot())
                .thenReturn(TelephonyManager.PREPARE_UNATTENDED_REBOOT_SUCCESS);
        when(mMockInjector.getTelephonyManager()).thenReturn(mMockTelephonyManager);

        com.android.server.scheduling.rebootscheduler.condition.Engine mockEngine =
                mock(com.android.server.scheduling.rebootscheduler.condition.Engine.class);
        when(mockEngine.filterEligibleRequests(any()))
                .thenAnswer(
                        invocation -> {
                            java.util.List<RebootRequest> requests = invocation.getArgument(0);
                            return requests != null
                                    ? new java.util.HashSet<>(requests)
                                    : new java.util.HashSet<>();
                        });
        when(mMockInjector.getEngine()).thenReturn(mockEngine);

        mMockHandler = mock(Handler.class);
        doAnswer(
                        invocation -> {
                            Runnable runnable = invocation.getArgument(0);
                            runnable.run();
                            return true;
                        })
                .when(mMockHandler)
                .post(any(Runnable.class));

        mCoordinator = new RebootEvaluationCoordinator(mMockInjector, mMockHandler, mMockCallback);
    }

    @After
    public void tearDown() {
        mSession.finishMocking();
    }

    @Test
    public void launch_nullRequests_throwsException() {
        assertThrows(IllegalArgumentException.class, () -> mCoordinator.launch(null));
    }

    @Test
    public void launch_emptyRequests_throwsException() {
        assertThrows(
                IllegalArgumentException.class, () -> mCoordinator.launch(Collections.emptyList()));
    }

    @Test
    public void launch_acquiresAndReleasesWakeLock_inOrder() {
        RebootRequest request = createRebootRequest(RebootRequestMechanism.REGULAR_REBOOT, false);

        mCoordinator.launch(Collections.singletonList(request));

        verify(mMockWakeLock).setReferenceCounted(false);
        InOrder inOrder = inOrder(mMockWakeLock, mMockCallback);
        inOrder.verify(mMockWakeLock).acquire(WAKE_LOCK_TIMEOUT);
        inOrder.verify(mMockCallback)
                .onRebootFailed(RebootEvaluationCoordinator.FAILURE_REASON_REGULAR_REBOOT_FAILED);
        inOrder.verify(mMockWakeLock).release();
    }

    @Test
    public void launch_alreadyExecuting_throwsException() {
        Queue<Runnable> runnables = new ArrayDeque<>();
        doAnswer(
                        invocation -> {
                            runnables.add(invocation.getArgument(0));
                            return true;
                        })
                .when(mMockHandler)
                .post(any(Runnable.class));
        RebootRequest request = createRebootRequest(RebootRequestMechanism.REGULAR_REBOOT, false);

        mCoordinator.launch(Collections.singletonList(request));
        Runnable transitionRunnable = runnables.poll();
        if (transitionRunnable != null) {
            transitionRunnable.run();
        }

        assertTrue(mCoordinator.isExecuting());
        assertThrows(
                IllegalStateException.class,
                () -> mCoordinator.launch(Collections.singletonList(request)));
    }

    @Test
    public void launch_regularReboot_noPreRebootNotification_success() {
        RebootRequest request = createRebootRequest(RebootRequestMechanism.REGULAR_REBOOT, false);

        mCoordinator.launch(Collections.singletonList(request));

        assertFalse(mCoordinator.isExecuting());
        verify(mMockInjector).performRegularReboot();
        verify(mMockCallback)
                .onRebootFailed(RebootEvaluationCoordinator.FAILURE_REASON_REGULAR_REBOOT_FAILED);
    }

    @Test
    public void launch_resumeOnReboot_noPreRebootNotification_success() {
        RebootRequest request = createRebootRequest(RebootRequestMechanism.RESUME_ON_REBOOT, false);
        when(mMockInjector.performResumeOnReboot())
                .thenReturn(RecoverySystem.RESUME_ON_REBOOT_REBOOT_ERROR_UNSPECIFIED);

        mCoordinator.launch(Collections.singletonList(request));

        assertFalse(mCoordinator.isExecuting());
        verify(mMockInjector).performResumeOnReboot();
    }

    @Test
    public void launch_resumeOnReboot_lskfNotCaptured() {
        RebootRequest request = createRebootRequest(RebootRequestMechanism.RESUME_ON_REBOOT, false);
        when(mMockInjector.performResumeOnReboot())
                .thenReturn(RecoverySystem.RESUME_ON_REBOOT_REBOOT_ERROR_LSKF_NOT_CAPTURED);

        mCoordinator.launch(Collections.singletonList(request));

        assertFalse(mCoordinator.isExecuting());
        verify(mMockInjector).performResumeOnReboot();
        verify(mMockCallback)
                .onRebootFailed(RebootEvaluationCoordinator.FAILURE_REASON_NOT_CAPTURED_LSKF);
    }

    @Test
    public void launch_mixedMechanisms_prefersRegularReboot() {
        RebootRequest request1 =
                createRebootRequest(RebootRequestMechanism.RESUME_ON_REBOOT, false);
        RebootRequest request2 = createRebootRequest(RebootRequestMechanism.REGULAR_REBOOT, false);

        mCoordinator.launch(Arrays.asList(request1, request2));

        assertFalse(mCoordinator.isExecuting());
        verify(mMockInjector).performRegularReboot();
        verify(mMockCallback)
                .onRebootFailed(RebootEvaluationCoordinator.FAILURE_REASON_REGULAR_REBOOT_FAILED);
    }

    @Test
    public void launch_preRebootNotification_success() {
        RebootRequest request = createRebootRequest(RebootRequestMechanism.RESUME_ON_REBOOT, true);
        PreparedRebootResult mockResult = mock(PreparedRebootResult.class);
        when(mockResult.isSuccessful()).thenReturn(true);
        mockPreparedRebootCall(request, mockResult, OneShotServiceCall.FAILURE_TYPE_NONE);

        mCoordinator.launch(Collections.singletonList(request));

        assertFalse(mCoordinator.isExecuting());
        verify(mMockInjector).performResumeOnReboot();
        verify(mMockCallback)
                .onRebootFailed(RebootEvaluationCoordinator.FAILURE_REASON_RESUME_ON_REBOOT_FAILED);
    }

    @Test
    public void launch_preRebootNotification_failure() {
        RebootRequest request = createRebootRequest(RebootRequestMechanism.RESUME_ON_REBOOT, true);
        PreparedRebootResult mockResult = mock(PreparedRebootResult.class);
        when(mockResult.isSuccessful()).thenReturn(false);
        mockPreparedRebootCall(request, mockResult, OneShotServiceCall.FAILURE_TYPE_NONE);

        mCoordinator.launch(Collections.singletonList(request));

        assertFalse(mCoordinator.isExecuting());
        verify(mMockInjector, never()).performResumeOnReboot();
        verify(mMockCallback)
                .onRebootFailed(
                        RebootEvaluationCoordinator.FAILURE_REASON_CLIENT_NOTIFICATION_FAILED);
    }

    @Test
    public void launch_preRebootNotification_serviceCallFailure() {
        RebootRequest request = createRebootRequest(RebootRequestMechanism.RESUME_ON_REBOOT, true);
        mockPreparedRebootCall(request, null, OneShotServiceCall.FAILURE_TYPE_DISCONNECTED);

        mCoordinator.launch(Collections.singletonList(request));

        assertFalse(mCoordinator.isExecuting());
        verify(mMockInjector, never()).performResumeOnReboot();
        verify(mMockCallback)
                .onRebootFailed(
                        RebootEvaluationCoordinator.FAILURE_REASON_CLIENT_NOTIFICATION_FAILED);
    }

    @Test
    public void launch_simPinReplay_unsupportedOperation_success() {
        RebootRequest request = createRebootRequest(RebootRequestMechanism.REGULAR_REBOOT, false);
        doThrow(new UnsupportedOperationException())
                .when(mMockTelephonyManager)
                .prepareForUnattendedReboot();

        mCoordinator.launch(Collections.singletonList(request));

        assertFalse(mCoordinator.isExecuting());
        verify(mMockInjector).performRegularReboot();
        verify(mMockCallback)
                .onRebootFailed(RebootEvaluationCoordinator.FAILURE_REASON_REGULAR_REBOOT_FAILED);
    }

    @Test
    public void launch_simPinReplay_fails() {
        RebootRequest request = createRebootRequest(RebootRequestMechanism.REGULAR_REBOOT, false);
        when(mMockTelephonyManager.prepareForUnattendedReboot())
                .thenReturn(TelephonyManager.PREPARE_UNATTENDED_REBOOT_ERROR);

        mCoordinator.launch(Collections.singletonList(request));

        assertFalse(mCoordinator.isExecuting());
        verify(mMockInjector, never()).performRegularReboot();
        verify(mMockCallback)
                .onRebootFailed(RebootEvaluationCoordinator.FAILURE_REASON_SIM_PIN_REPLAY_FAILED);
    }

    @Test
    public void injector_performRegularReboot_success() throws Exception {
        Context context = mock(Context.class);
        PowerManager powerManager = mock(PowerManager.class);
        when(context.getSystemService(PowerManager.class)).thenReturn(powerManager);
        RebootEvaluationCoordinator.Injector injector =
                new RebootEvaluationCoordinator.Injector(context, mMockLskfPreparationMonitor);

        injector.performRegularReboot();

        ExtendedMockito.verify(() -> RecoverySystem.clearPrepareForUnattendedUpdate(context));
        verify(powerManager).reboot("Reboot performed by RebootScheduler");
    }

    @Test
    public void injector_performRegularReboot_ioException() throws Exception {
        Context context = mock(Context.class);
        PowerManager powerManager = mock(PowerManager.class);
        when(context.getSystemService(PowerManager.class)).thenReturn(powerManager);
        ExtendedMockito.doThrow(new IOException())
                .when(() -> RecoverySystem.clearPrepareForUnattendedUpdate(context));
        RebootEvaluationCoordinator.Injector injector =
                new RebootEvaluationCoordinator.Injector(context, mMockLskfPreparationMonitor);

        injector.performRegularReboot();

        ExtendedMockito.verify(() -> RecoverySystem.clearPrepareForUnattendedUpdate(context));
        verify(powerManager, never()).reboot(any());
    }

    @Test
    public void injector_performRegularReboot_unsupportedOperationException() throws Exception {
        Context context = mock(Context.class);
        PowerManager powerManager = mock(PowerManager.class);
        when(context.getSystemService(PowerManager.class)).thenReturn(powerManager);
        doThrow(new UnsupportedOperationException()).when(powerManager).reboot(any());
        RebootEvaluationCoordinator.Injector injector =
                new RebootEvaluationCoordinator.Injector(context, mMockLskfPreparationMonitor);

        injector.performRegularReboot();

        ExtendedMockito.verify(() -> RecoverySystem.clearPrepareForUnattendedUpdate(context));
        verify(powerManager).reboot("Reboot performed by RebootScheduler");
    }

    @Test
    public void injector_performResumeOnReboot_success() throws Exception {
        Context context = mock(Context.class);
        PowerManager powerManager = mock(PowerManager.class);
        when(context.getSystemService(PowerManager.class)).thenReturn(powerManager);
        ExtendedMockito.doReturn(RecoverySystem.RESUME_ON_REBOOT_REBOOT_ERROR_NONE)
                .when(
                        () ->
                                RecoverySystem.rebootAndApply(
                                        context, "Reboot performed by RebootScheduler", false));
        RebootEvaluationCoordinator.Injector injector =
                new RebootEvaluationCoordinator.Injector(context, mMockLskfPreparationMonitor);

        int result = injector.performResumeOnReboot();

        ExtendedMockito.verify(
                () ->
                        RecoverySystem.rebootAndApply(
                                context, "Reboot performed by RebootScheduler", false));
        assertEquals(RecoverySystem.RESUME_ON_REBOOT_REBOOT_ERROR_NONE, result);
    }

    @Test
    public void injector_performResumeOnReboot_ioException() throws Exception {
        Context context = mock(Context.class);
        PowerManager powerManager = mock(PowerManager.class);
        when(context.getSystemService(PowerManager.class)).thenReturn(powerManager);
        ExtendedMockito.doThrow(new IOException())
                .when(
                        () ->
                                RecoverySystem.rebootAndApply(
                                        context, "Reboot performed by RebootScheduler", false));
        RebootEvaluationCoordinator.Injector injector =
                new RebootEvaluationCoordinator.Injector(context, mMockLskfPreparationMonitor);

        int result = injector.performResumeOnReboot();

        ExtendedMockito.verify(
                () ->
                        RecoverySystem.rebootAndApply(
                                context, "Reboot performed by RebootScheduler", false));
        assertEquals(RecoverySystem.RESUME_ON_REBOOT_REBOOT_ERROR_UNSPECIFIED, result);
    }

    @Test
    public void injector_createWakeLock_returnsPartialWakeLock() {
        Context context = mock(Context.class);
        PowerManager powerManager = mock(PowerManager.class);
        when(context.getSystemService(PowerManager.class)).thenReturn(powerManager);
        PowerManager.WakeLock mockWakeLock = mock(PowerManager.WakeLock.class);
        when(powerManager.newWakeLock(eq(PowerManager.PARTIAL_WAKE_LOCK), anyString()))
                .thenReturn(mockWakeLock);
        RebootEvaluationCoordinator.Injector injector =
                new RebootEvaluationCoordinator.Injector(context, mMockLskfPreparationMonitor);

        PowerManager.WakeLock wakeLock = injector.createWakeLock();

        assertEquals(mockWakeLock, wakeLock);
        verify(powerManager).newWakeLock(eq(PowerManager.PARTIAL_WAKE_LOCK), anyString());
    }

    @Test
    public void launch_conditionsNotMet_failsWithRebootConditionsNotMet() {
        com.android.server.scheduling.rebootscheduler.condition.Engine mockEngine =
                mock(com.android.server.scheduling.rebootscheduler.condition.Engine.class);
        when(mockEngine.filterEligibleRequests(any())).thenReturn(Collections.emptySet());
        when(mMockInjector.getEngine()).thenReturn(mockEngine);

        RebootRequest request = createRebootRequest(RebootRequestMechanism.REGULAR_REBOOT, false);

        mCoordinator.launch(Collections.singletonList(request));

        assertFalse(mCoordinator.isExecuting());
        verify(mMockInjector, never()).performRegularReboot();
        verify(mMockCallback)
                .onRebootFailed(
                        RebootEvaluationCoordinator.FAILURE_REASON_REBOOT_CONDITIONS_NOT_MET);
    }

    @Test
    public void launch_conditionsMetForSubset_filtersRequests() {
        RebootRequest request1 = createRebootRequest(RebootRequestMechanism.REGULAR_REBOOT, true);
        RebootRequest request2 = createRebootRequest(RebootRequestMechanism.REGULAR_REBOOT, true);

        com.android.server.scheduling.rebootscheduler.condition.Engine mockEngine =
                mock(com.android.server.scheduling.rebootscheduler.condition.Engine.class);
        when(mockEngine.filterEligibleRequests(any())).thenReturn(Collections.singleton(request1));
        when(mMockInjector.getEngine()).thenReturn(mockEngine);

        PreparedRebootResult mockResult = mock(PreparedRebootResult.class);
        when(mockResult.isSuccessful()).thenReturn(true);
        mockPreparedRebootCall(request1, mockResult, OneShotServiceCall.FAILURE_TYPE_NONE);

        mCoordinator.launch(Arrays.asList(request1, request2));

        assertFalse(mCoordinator.isExecuting());
        verify(mMockInjector).createPreparedRebootCall(request1);
        verify(mMockInjector, never()).createPreparedRebootCall(request2);
        verify(mMockInjector).performRegularReboot();
    }

    @Test
    public void injector_getEngine_returnsEngine() {
        Context context = mock(Context.class);
        PowerManager powerManager = mock(PowerManager.class);
        when(context.getSystemService(PowerManager.class)).thenReturn(powerManager);
        com.android.server.scheduling.rebootscheduler.condition.Engine engine =
                mock(com.android.server.scheduling.rebootscheduler.condition.Engine.class);
        RebootEvaluationCoordinator.Injector injector =
                new RebootEvaluationCoordinator.Injector(
                        context, mMockLskfPreparationMonitor, engine);

        assertEquals(engine, injector.getEngine());
    }

    @Test
    public void launch_multipleRequests_allIneligible_failsWithRebootConditionsNotMet() {
        RebootRequest req1 = createRebootRequest(RebootRequestMechanism.REGULAR_REBOOT, true);
        RebootRequest req2 = createRebootRequest(RebootRequestMechanism.RESUME_ON_REBOOT, true);

        com.android.server.scheduling.rebootscheduler.condition.Engine mockEngine =
                mock(com.android.server.scheduling.rebootscheduler.condition.Engine.class);
        when(mockEngine.filterEligibleRequests(any())).thenReturn(Collections.emptySet());
        when(mMockInjector.getEngine()).thenReturn(mockEngine);

        mCoordinator.launch(Arrays.asList(req1, req2));

        assertFalse(mCoordinator.isExecuting());
        verify(mMockInjector, never()).performRegularReboot();
        verify(mMockInjector, never()).performResumeOnReboot();
        verify(mMockInjector, never()).createPreparedRebootCall(any());
        verify(mMockCallback)
                .onRebootFailed(
                        RebootEvaluationCoordinator.FAILURE_REASON_REBOOT_CONDITIONS_NOT_MET);
    }

    @Test
    public void launch_resumeOnReboot_conditionsNotMet_failsWithRebootConditionsNotMet() {
        RebootRequest request = createRebootRequest(RebootRequestMechanism.RESUME_ON_REBOOT, false);
        when(mMockLskfPreparationMonitor.isLsfkPrepared()).thenReturn(true);

        com.android.server.scheduling.rebootscheduler.condition.Engine mockEngine =
                mock(com.android.server.scheduling.rebootscheduler.condition.Engine.class);
        when(mockEngine.filterEligibleRequests(any())).thenReturn(Collections.emptySet());
        when(mMockInjector.getEngine()).thenReturn(mockEngine);

        mCoordinator.launch(Collections.singletonList(request));

        assertFalse(mCoordinator.isExecuting());
        verify(mMockInjector, never()).performResumeOnReboot();
        verify(mMockCallback)
                .onRebootFailed(
                        RebootEvaluationCoordinator.FAILURE_REASON_REBOOT_CONDITIONS_NOT_MET);
    }

    private RebootRequest createRebootRequest(
            int mechanism, boolean requiresPreRebootNotification) {
        RebootRequest request = new RebootRequest();
        request.mechanism = mechanism;
        request.requiresPreRebootNotification = requiresPreRebootNotification;
        request.clientId = new RebootClientId();
        return request;
    }

    private void mockPreparedRebootCall(
            RebootRequest request, PreparedRebootResult result, int failure) {
        OneShotServiceCall<IRebootSchedulerListener, PreparedRebootResult> call =
                mock(OneShotServiceCall.class);
        doAnswer(
                        invocation -> {
                            OneShotServiceCall.Callback<PreparedRebootResult> callback =
                                    invocation.getArgument(0);
                            callback.onFinished(result, failure);
                            return null;
                        })
                .when(call)
                .execute(any());
        when(mMockInjector.createPreparedRebootCall(request)).thenReturn(call);
    }
}
