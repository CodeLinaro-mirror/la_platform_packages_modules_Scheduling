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
package com.android.server.scheduling.rebootscheduler.connection;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.scheduling.IPreparedRebootCallback;
import android.scheduling.IRebootSchedulerListener;
import android.scheduling.RebootClientId;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class RebootListenerCallsFactoryTest {

    private static final String TEST_PKG = "com.test.pkg";
    private static final String TEST_CLASS = "com.test.pkg.TestService";
    private static final String TEST_TAG = "test_tag";
    private static final ComponentName TEST_COMPONENT = new ComponentName(TEST_PKG, TEST_CLASS);
    /// TODO: Replace the hardcoded action with
    // RebootSchedulerBinderProvider.ACTION_BIND_REBOOT_SCHEDULER_LISTENER
    // after ag/38912677 is integrated
    private static final String ACTION_BIND_REBOOT_SCHEDULER_LISTENER =
            "android.scheduling.action.BIND_REBOOT_SCHEDULER_LISTENER";

    private Context mContext;
    private PackageManager mPackageManager;
    private IRebootSchedulerListener mMockService;
    private IBinder mBinder;

    @Before
    public void setUp() {
        mContext = mock(Context.class);
        mPackageManager = mock(PackageManager.class);
        mMockService = mock(IRebootSchedulerListener.class);
        mBinder = new TestBinder(mMockService);

        doReturn(mPackageManager).when(mContext).getPackageManager();
    }

    @Test
    public void preparedRebootResult_isSuccessful() {
        RebootListenerCallsFactory.PreparedRebootResult resultSuccess =
                new RebootListenerCallsFactory.PreparedRebootResult(null);
        RebootListenerCallsFactory.PreparedRebootResult resultFailure =
                new RebootListenerCallsFactory.PreparedRebootResult("reason");

        assertThat(resultSuccess.isSuccessful()).isTrue();
        assertThat(resultSuccess.getFailure()).isNull();
        assertThat(resultFailure.isSuccessful()).isFalse();
        assertThat(resultFailure.getFailure()).isEqualTo("reason");
    }

    @Test
    public void getServiceComponentName_noServicesFound_returnsNull() {
        doReturn(Collections.emptyList())
                .when(mPackageManager)
                .queryIntentServices(any(), anyInt());
        RebootClientId clientId = createRebootClientId(TEST_PKG, TEST_TAG);
        OneShotServiceCall<
                        IRebootSchedulerListener, RebootListenerCallsFactory.PreparedRebootResult>
                call = RebootListenerCallsFactory.createPreparedRebootCall(mContext, clientId);

        assertThat(call.getServiceComponentName()).isNull();
    }

    @Test
    public void getServiceComponentName_nullServicesFound_returnsNull() {
        doReturn(null).when(mPackageManager).queryIntentServices(any(), anyInt());
        RebootClientId clientId = createRebootClientId(TEST_PKG, TEST_TAG);
        OneShotServiceCall<
                        IRebootSchedulerListener, RebootListenerCallsFactory.PreparedRebootResult>
                call = RebootListenerCallsFactory.createPreparedRebootCall(mContext, clientId);

        assertThat(call.getServiceComponentName()).isNull();
    }

    @Test
    public void getServiceComponentName_servicesFoundButNoServiceInfo_returnsNull() {
        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = null;
        doReturn(Collections.singletonList(resolveInfo))
                .when(mPackageManager)
                .queryIntentServices(any(), anyInt());
        RebootClientId clientId = createRebootClientId(TEST_PKG, TEST_TAG);
        OneShotServiceCall<
                        IRebootSchedulerListener, RebootListenerCallsFactory.PreparedRebootResult>
                call = RebootListenerCallsFactory.createPreparedRebootCall(mContext, clientId);

        assertThat(call.getServiceComponentName()).isNull();
    }

    @Test
    public void getServiceComponentName_serviceFound_returnsComponentName() {
        setupPackageManagerToReturnService();
        RebootClientId clientId = createRebootClientId(TEST_PKG, TEST_TAG);
        OneShotServiceCall<
                        IRebootSchedulerListener, RebootListenerCallsFactory.PreparedRebootResult>
                call = RebootListenerCallsFactory.createPreparedRebootCall(mContext, clientId);

        assertThat(call.getServiceComponentName()).isEqualTo(TEST_COMPONENT);
    }

    @Test
    public void getServiceComponentName_multipleServices_returnsFirstValidComponentName() {
        ResolveInfo invalidResolveInfo = new ResolveInfo();
        invalidResolveInfo.serviceInfo = null;
        ResolveInfo validResolveInfo = new ResolveInfo();
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PKG;
        serviceInfo.name = TEST_CLASS;
        validResolveInfo.serviceInfo = serviceInfo;
        doAnswer(
                        invocation -> {
                            Intent intent = invocation.getArgument(0);
                            if (ACTION_BIND_REBOOT_SCHEDULER_LISTENER.equals(intent.getAction())
                                    && TEST_PKG.equals(intent.getPackage())) {
                                return java.util.Arrays.asList(
                                        invalidResolveInfo, validResolveInfo);
                            }
                            return Collections.emptyList();
                        })
                .when(mPackageManager)
                .queryIntentServices(any(), anyInt());
        RebootClientId clientId = createRebootClientId(TEST_PKG, TEST_TAG);
        OneShotServiceCall<
                        IRebootSchedulerListener, RebootListenerCallsFactory.PreparedRebootResult>
                call = RebootListenerCallsFactory.createPreparedRebootCall(mContext, clientId);

        assertThat(call.getServiceComponentName()).isEqualTo(TEST_COMPONENT);
    }

    @Test
    public void createPreparedRebootCall_noServiceFound_returnsUnauthorized() throws Exception {
        doReturn(Collections.emptyList())
                .when(mPackageManager)
                .queryIntentServices(any(), anyInt());
        RebootClientId clientId = createRebootClientId(TEST_PKG, TEST_TAG);
        OneShotServiceCall<
                        IRebootSchedulerListener, RebootListenerCallsFactory.PreparedRebootResult>
                call = RebootListenerCallsFactory.createPreparedRebootCall(mContext, clientId);
        AtomicReference<RebootListenerCallsFactory.PreparedRebootResult> resultRef =
                new AtomicReference<>();
        AtomicInteger failureRef = new AtomicInteger(-1);
        CountDownLatch latch = new CountDownLatch(1);

        call.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    failureRef.set(failure);
                    latch.countDown();
                });

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(failureRef.get()).isEqualTo(OneShotServiceCall.FAILURE_TYPE_UNAUTHORIZED);
        assertThat(resultRef.get()).isNull();
    }

    @Test
    public void createPreparedRebootCall_serviceFoundAndReturnsSuccess_returnsSuccessResult()
            throws Exception {
        setupPackageManagerToReturnService();
        doReturn(true).when(mContext).bindService(any(), any(), anyInt());
        doAnswer(
                        invocation -> {
                            IPreparedRebootCallback callback = invocation.getArgument(1);
                            callback.onSuccess();
                            return null;
                        })
                .when(mMockService)
                .onRebootPrepared(eq(TEST_TAG), any());
        RebootClientId clientId = createRebootClientId(TEST_PKG, TEST_TAG);
        OneShotServiceCall<
                        IRebootSchedulerListener, RebootListenerCallsFactory.PreparedRebootResult>
                call = RebootListenerCallsFactory.createPreparedRebootCall(mContext, clientId);
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        AtomicReference<RebootListenerCallsFactory.PreparedRebootResult> resultRef =
                new AtomicReference<>();
        AtomicInteger failureRef = new AtomicInteger(-1);
        CountDownLatch latch = new CountDownLatch(1);

        call.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    failureRef.set(failure);
                    latch.countDown();
                });
        verify(mContext).bindService(any(), connectionCaptor.capture(), anyInt());
        connectionCaptor
                .getValue()
                .onServiceConnected(TEST_COMPONENT, mBinder);

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(failureRef.get()).isEqualTo(OneShotServiceCall.FAILURE_TYPE_NONE);
        assertThat(resultRef.get()).isNotNull();
        assertThat(resultRef.get().isSuccessful()).isTrue();
    }

    @Test
    public void createPreparedRebootCall_serviceFoundAndReturnsFailure_returnsFailureResult()
            throws Exception {
        setupPackageManagerToReturnService();
        doReturn(true).when(mContext).bindService(any(), any(), anyInt());
        doAnswer(
                        invocation -> {
                            IPreparedRebootCallback callback = invocation.getArgument(1);
                            callback.onFailure("Not ready");
                            return null;
                        })
                .when(mMockService)
                .onRebootPrepared(eq(TEST_TAG), any());
        RebootClientId clientId = createRebootClientId(TEST_PKG, TEST_TAG);
        OneShotServiceCall<
                        IRebootSchedulerListener, RebootListenerCallsFactory.PreparedRebootResult>
                call = RebootListenerCallsFactory.createPreparedRebootCall(mContext, clientId);
        AtomicReference<RebootListenerCallsFactory.PreparedRebootResult> resultRef =
                new AtomicReference<>();
        AtomicInteger failureRef = new AtomicInteger(-1);
        CountDownLatch latch = new CountDownLatch(1);

        call.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    failureRef.set(failure);
                    latch.countDown();
                });
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        verify(mContext).bindService(any(), connectionCaptor.capture(), anyInt());
        connectionCaptor
                .getValue()
                .onServiceConnected(TEST_COMPONENT, mBinder);

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(failureRef.get()).isEqualTo(OneShotServiceCall.FAILURE_TYPE_NONE);
        assertThat(resultRef.get()).isNotNull();
        assertThat(resultRef.get().isSuccessful()).isFalse();
        assertThat(resultRef.get().getFailure()).isEqualTo("Not ready");
    }

    private RebootClientId createRebootClientId(String packageName, String attributionTag) {
        RebootClientId clientId = new RebootClientId();
        clientId.packageName = packageName;
        clientId.submoduleTag = attributionTag;
        return clientId;
    }

    private void setupPackageManagerToReturnService() {
        ResolveInfo resolveInfo = new ResolveInfo();
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_PKG;
        serviceInfo.name = TEST_CLASS;
        resolveInfo.serviceInfo = serviceInfo;

        doAnswer(
                        invocation -> {
                            Intent intent = invocation.getArgument(0);
                            if (ACTION_BIND_REBOOT_SCHEDULER_LISTENER.equals(intent.getAction())
                                    && TEST_PKG.equals(intent.getPackage())) {
                                return Collections.singletonList(resolveInfo);
                            }
                            return Collections.emptyList();
                        })
                .when(mPackageManager)
                .queryIntentServices(any(), anyInt());
    }

    private static class TestBinder extends android.os.Binder {
        private final IRebootSchedulerListener mService;

        TestBinder(IRebootSchedulerListener service) {
            mService = service;
            attachInterface(service, IRebootSchedulerListener.DESCRIPTOR);
        }

        @Override
        public android.os.IInterface queryLocalInterface(String descriptor) {
            if (IRebootSchedulerListener.DESCRIPTOR.equals(descriptor)) {
                return mService;
            }
            return super.queryLocalInterface(descriptor);
        }
    }
}
