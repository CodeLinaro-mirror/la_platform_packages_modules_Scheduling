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
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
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

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.dx.mockito.inline.extended.StaticMockitoSession;
import com.android.server.scheduling.rebootscheduler.connection.OneShotServiceCall;
import com.android.server.scheduling.rebootscheduler.connection.RebootListenerCallsFactory.PreparedRebootResult;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.quality.Strictness;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.Queue;

public class RebootEvaluationCoordinatorTest {

    private RebootEvaluationCoordinator.Injector mInjector;
    private RebootEvaluationCoordinator.Callback mCallback;

    private RebootEvaluationCoordinator mCoordinator;
    private StaticMockitoSession mSession;
    private Handler mHandler;

    @Before
    public void setUp() {
        mSession =
                ExtendedMockito.mockitoSession()
                        .mockStatic(RecoverySystem.class)
                        .strictness(Strictness.LENIENT)
                        .startMocking();
        mInjector = mock(RebootEvaluationCoordinator.Injector.class);
        mCallback = mock(RebootEvaluationCoordinator.Callback.class);

        mHandler = mock(Handler.class);
        doAnswer(
                        invocation -> {
                            Runnable runnable = invocation.getArgument(0);
                            runnable.run();
                            return true;
                        })
                .when(mHandler)
                .post(any(Runnable.class));

        mCoordinator = new RebootEvaluationCoordinator(mInjector, mHandler, mCallback);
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
    public void launch_alreadyExecuting_throwsException() {
        Queue<Runnable> runnables = new ArrayDeque<>();
        doAnswer(
                        invocation -> {
                            runnables.add(invocation.getArgument(0));
                            return true;
                        })
                .when(mHandler)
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
        verify(mInjector).performRegularReboot();
        verify(mCallback)
                .onRebootFailed(RebootEvaluationCoordinator.FAILURE_REASON_REGULAR_REBOOT_FAILED);
    }

    @Test
    public void launch_resumeOnReboot_noPreRebootNotification_success() {
        RebootRequest request = createRebootRequest(RebootRequestMechanism.RESUME_ON_REBOOT, false);
        when(mInjector.performResumeOnReboot())
                .thenReturn(RecoverySystem.RESUME_ON_REBOOT_REBOOT_ERROR_UNSPECIFIED);

        mCoordinator.launch(Collections.singletonList(request));

        assertFalse(mCoordinator.isExecuting());
        verify(mInjector).performResumeOnReboot();
    }

    @Test
    public void launch_resumeOnReboot_lskfNotCaptured() {
        RebootRequest request = createRebootRequest(RebootRequestMechanism.RESUME_ON_REBOOT, false);
        when(mInjector.performResumeOnReboot())
                .thenReturn(RecoverySystem.RESUME_ON_REBOOT_REBOOT_ERROR_LSKF_NOT_CAPTURED);

        mCoordinator.launch(Collections.singletonList(request));

        assertFalse(mCoordinator.isExecuting());
        verify(mInjector).performResumeOnReboot();
        verify(mCallback)
                .onRebootFailed(RebootEvaluationCoordinator.FAILURE_REASON_NOT_CAPTURED_LSKF);
    }

    @Test
    public void launch_mixedMechanisms_prefersRegularReboot() {
        RebootRequest request1 =
                createRebootRequest(RebootRequestMechanism.RESUME_ON_REBOOT, false);
        RebootRequest request2 = createRebootRequest(RebootRequestMechanism.REGULAR_REBOOT, false);

        mCoordinator.launch(Arrays.asList(request1, request2));

        assertFalse(mCoordinator.isExecuting());
        verify(mInjector).performRegularReboot();
        verify(mCallback)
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
        verify(mInjector).performResumeOnReboot();
        verify(mCallback)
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
        verify(mInjector, never()).performResumeOnReboot();
        verify(mCallback)
                .onRebootFailed(
                        RebootEvaluationCoordinator.FAILURE_REASON_CLIENT_NOTIFICATION_FAILED);
    }

    @Test
    public void launch_preRebootNotification_serviceCallFailure() {
        RebootRequest request = createRebootRequest(RebootRequestMechanism.RESUME_ON_REBOOT, true);
        mockPreparedRebootCall(request, null, OneShotServiceCall.FAILURE_TYPE_DISCONNECTED);

        mCoordinator.launch(Collections.singletonList(request));

        assertFalse(mCoordinator.isExecuting());
        verify(mInjector, never()).performResumeOnReboot();
        verify(mCallback)
                .onRebootFailed(
                        RebootEvaluationCoordinator.FAILURE_REASON_CLIENT_NOTIFICATION_FAILED);
    }

    @Test
    public void injector_performRegularReboot_success() throws Exception {
        Context context = mock(Context.class);
        PowerManager powerManager = mock(PowerManager.class);
        when(context.getSystemService(PowerManager.class)).thenReturn(powerManager);
        RebootEvaluationCoordinator.Injector injector =
                new RebootEvaluationCoordinator.Injector(context);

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
                new RebootEvaluationCoordinator.Injector(context);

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
                new RebootEvaluationCoordinator.Injector(context);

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
                new RebootEvaluationCoordinator.Injector(context);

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
                new RebootEvaluationCoordinator.Injector(context);

        int result = injector.performResumeOnReboot();

        ExtendedMockito.verify(
                () ->
                        RecoverySystem.rebootAndApply(
                                context, "Reboot performed by RebootScheduler", false));
        assertEquals(RecoverySystem.RESUME_ON_REBOOT_REBOOT_ERROR_UNSPECIFIED, result);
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
        when(mInjector.createPreparedRebootCall(request)).thenReturn(call);
    }
}
