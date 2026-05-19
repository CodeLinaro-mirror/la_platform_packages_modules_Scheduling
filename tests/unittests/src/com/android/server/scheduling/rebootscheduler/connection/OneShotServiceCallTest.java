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

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.DeadObjectException;
import android.os.IBinder;
import android.os.IInterface;
import android.os.RemoteException;

import androidx.test.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public class OneShotServiceCallTest {

    private static final String TEST_PKG = "com.test.pkg";
    private static final String TEST_CLASS = "com.test.pkg.TestService";
    private static final ComponentName TEST_COMPONENT = new ComponentName(TEST_PKG, TEST_CLASS);

    private Context mContext;
    private IBinder mBinder;
    private ITestService mMockService;

    @Before
    public void setUp() {
        mContext = spy(InstrumentationRegistry.getContext());
        mBinder = new Binder();
        mMockService = mock(ITestService.class);
        doNothing().when(mContext).unbindService(any());
    }

    @Test
    public void execute_serviceConnected_invokesRemoteMethodAndReturnsSuccess() throws Exception {
        TestOneShotServiceCall serviceCall = new TestOneShotServiceCall(mContext, TEST_COMPONENT);
        doReturn(true)
                .when(mContext)
                .bindService(any(Intent.class), any(ServiceConnection.class), anyInt());
        doAnswer(
                        invocation -> {
                            Consumer<String> callback = invocation.getArgument(0);
                            callback.accept("Success");
                            return null;
                        })
                .when(mMockService)
                .serviceFoo(any());
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicInteger failureRef = new AtomicInteger(-1);
        CountDownLatch latch = new CountDownLatch(1);

        serviceCall.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    failureRef.set(failure);
                    latch.countDown();
                });
        verify(mContext).bindService(any(Intent.class), connectionCaptor.capture(), anyInt());
        connectionCaptor.getValue().onServiceConnected(TEST_COMPONENT, mBinder);

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(resultRef.get()).isEqualTo("Success");
        assertThat(failureRef.get()).isEqualTo(OneShotServiceCall.FAILURE_TYPE_NONE);
        verify(mContext).unbindService(connectionCaptor.getValue());
    }

    @Test
    public void execute_bindServiceFails_returnsUnauthorized() throws Exception {
        TestOneShotServiceCall serviceCall = new TestOneShotServiceCall(mContext, TEST_COMPONENT);
        doReturn(false)
                .when(mContext)
                .bindService(any(Intent.class), any(ServiceConnection.class), anyInt());
        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicInteger failureRef = new AtomicInteger(-1);
        CountDownLatch latch = new CountDownLatch(1);

        serviceCall.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    failureRef.set(failure);
                    latch.countDown();
                });

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(resultRef.get()).isNull();
        assertThat(failureRef.get()).isEqualTo(OneShotServiceCall.FAILURE_TYPE_UNAUTHORIZED);
        verify(mContext, never()).unbindService(any());
    }

    @Test
    public void execute_serviceConnectedThrowsDeadObjectException_returnsDisconnected()
            throws Exception {
        TestOneShotServiceCall serviceCall = new TestOneShotServiceCall(mContext, TEST_COMPONENT);
        doReturn(true)
                .when(mContext)
                .bindService(any(Intent.class), any(ServiceConnection.class), anyInt());
        doThrow(new DeadObjectException()).when(mMockService).serviceFoo(any());
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicInteger failureRef = new AtomicInteger(-1);
        CountDownLatch latch = new CountDownLatch(1);

        serviceCall.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    failureRef.set(failure);
                    latch.countDown();
                });
        verify(mContext).bindService(any(Intent.class), connectionCaptor.capture(), anyInt());
        connectionCaptor.getValue().onServiceConnected(TEST_COMPONENT, mBinder);

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(resultRef.get()).isNull();
        assertThat(failureRef.get()).isEqualTo(OneShotServiceCall.FAILURE_TYPE_DISCONNECTED);
        verify(mContext).unbindService(connectionCaptor.getValue());
    }

    @Test
    public void execute_serviceConnectedThrowsRemoteException_returnsUnknown() throws Exception {
        TestOneShotServiceCall serviceCall = new TestOneShotServiceCall(mContext, TEST_COMPONENT);
        doReturn(true)
                .when(mContext)
                .bindService(any(Intent.class), any(ServiceConnection.class), anyInt());
        doThrow(new RemoteException()).when(mMockService).serviceFoo(any());
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicInteger failureRef = new AtomicInteger(-1);
        CountDownLatch latch = new CountDownLatch(1);

        serviceCall.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    failureRef.set(failure);
                    latch.countDown();
                });
        verify(mContext).bindService(any(Intent.class), connectionCaptor.capture(), anyInt());
        connectionCaptor.getValue().onServiceConnected(TEST_COMPONENT, mBinder);

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(resultRef.get()).isNull();
        assertThat(failureRef.get()).isEqualTo(OneShotServiceCall.FAILURE_TYPE_UNKNOWN);
        verify(mContext).unbindService(connectionCaptor.getValue());
    }

    @Test
    public void execute_onServiceDisconnected_returnsDisconnected() throws Exception {
        TestOneShotServiceCall serviceCall = new TestOneShotServiceCall(mContext, TEST_COMPONENT);
        doReturn(true)
                .when(mContext)
                .bindService(any(Intent.class), any(ServiceConnection.class), anyInt());
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicInteger failureRef = new AtomicInteger(-1);
        CountDownLatch latch = new CountDownLatch(1);

        serviceCall.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    failureRef.set(failure);
                    latch.countDown();
                });
        verify(mContext).bindService(any(Intent.class), connectionCaptor.capture(), anyInt());
        connectionCaptor.getValue().onServiceDisconnected(TEST_COMPONENT);

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(resultRef.get()).isNull();
        assertThat(failureRef.get()).isEqualTo(OneShotServiceCall.FAILURE_TYPE_DISCONNECTED);
        verify(mContext).unbindService(connectionCaptor.getValue());
    }

    @Test
    public void execute_onBindingDied_returnsDisconnected() throws Exception {
        TestOneShotServiceCall serviceCall = new TestOneShotServiceCall(mContext, TEST_COMPONENT);
        doReturn(true)
                .when(mContext)
                .bindService(any(Intent.class), any(ServiceConnection.class), anyInt());
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicInteger failureRef = new AtomicInteger(-1);
        CountDownLatch latch = new CountDownLatch(1);

        serviceCall.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    failureRef.set(failure);
                    latch.countDown();
                });
        verify(mContext).bindService(any(Intent.class), connectionCaptor.capture(), anyInt());
        connectionCaptor.getValue().onBindingDied(TEST_COMPONENT);

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(resultRef.get()).isNull();
        assertThat(failureRef.get()).isEqualTo(OneShotServiceCall.FAILURE_TYPE_DISCONNECTED);
        verify(mContext).unbindService(connectionCaptor.getValue());
    }

    @Test
    public void execute_onNullBinding_returnsUnauthorized() throws Exception {
        TestOneShotServiceCall serviceCall = new TestOneShotServiceCall(mContext, TEST_COMPONENT);
        doReturn(true)
                .when(mContext)
                .bindService(any(Intent.class), any(ServiceConnection.class), anyInt());
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicInteger failureRef = new AtomicInteger(-1);
        CountDownLatch latch = new CountDownLatch(1);

        serviceCall.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    failureRef.set(failure);
                    latch.countDown();
                });
        verify(mContext).bindService(any(Intent.class), connectionCaptor.capture(), anyInt());
        connectionCaptor.getValue().onNullBinding(TEST_COMPONENT);

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(resultRef.get()).isNull();
        assertThat(failureRef.get()).isEqualTo(OneShotServiceCall.FAILURE_TYPE_UNAUTHORIZED);
        verify(mContext).unbindService(connectionCaptor.getValue());
    }

    @Test
    public void execute_nullComponentName_returnsUnauthorized() throws Exception {
        TestOneShotServiceCall serviceCall = new TestOneShotServiceCall(mContext, null);
        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicInteger failureRef = new AtomicInteger(-1);
        CountDownLatch latch = new CountDownLatch(1);

        serviceCall.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    failureRef.set(failure);
                    latch.countDown();
                });

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(resultRef.get()).isNull();
        assertThat(failureRef.get()).isEqualTo(OneShotServiceCall.FAILURE_TYPE_UNAUTHORIZED);
        verify(mContext, never()).bindService(any(), any(), anyInt());
    }

    @Test
    public void execute_timeoutOccurs_returnsTimeout() throws Exception {
        TestOneShotServiceCall serviceCall = new TestOneShotServiceCall(mContext, 100L);
        doReturn(true)
                .when(mContext)
                .bindService(any(Intent.class), any(ServiceConnection.class), anyInt());
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicInteger failureRef = new AtomicInteger(-1);
        CountDownLatch latch = new CountDownLatch(1);

        serviceCall.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    failureRef.set(failure);
                    latch.countDown();
                });

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(resultRef.get()).isNull();
        assertThat(failureRef.get()).isEqualTo(OneShotServiceCall.FAILURE_TYPE_TIMEOUT);
        verify(mContext).bindService(any(Intent.class), connectionCaptor.capture(), anyInt());
        verify(mContext).unbindService(connectionCaptor.getValue());
    }

    @Test
    public void execute_onServiceConnectedAfterFinished_doesNothing() throws Exception {
        TestOneShotServiceCall serviceCall = new TestOneShotServiceCall(mContext, 100L);
        doReturn(true)
                .when(mContext)
                .bindService(any(Intent.class), any(ServiceConnection.class), anyInt());
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicInteger failureRef = new AtomicInteger(-1);
        CountDownLatch latch = new CountDownLatch(1);

        serviceCall.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    failureRef.set(failure);
                    latch.countDown();
                });

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(failureRef.get()).isEqualTo(OneShotServiceCall.FAILURE_TYPE_TIMEOUT);
        verify(mContext).bindService(any(Intent.class), connectionCaptor.capture(), anyInt());
        connectionCaptor.getValue().onServiceConnected(TEST_COMPONENT, mBinder);

        verify(mMockService, never()).serviceFoo(any());
    }

    @Test
    public void execute_remoteMethodInvokesCallbackTwice_callbackOnlyCalledOnce() throws Exception {
        TestOneShotServiceCall serviceCall = new TestOneShotServiceCall(mContext, TEST_COMPONENT);
        CountDownLatch latch = new CountDownLatch(2);
        doReturn(true)
                .when(mContext)
                .bindService(any(Intent.class), any(ServiceConnection.class), anyInt());
        doAnswer(
                        invocation -> {
                            Consumer<String> callback = invocation.getArgument(0);
                            callback.accept("Success1");
                            callback.accept("Success2");
                            latch.countDown();
                            return null;
                        })
                .when(mMockService)
                .serviceFoo(any());
        ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        AtomicReference<String> resultRef = new AtomicReference<>();
        AtomicInteger callbackCount = new AtomicInteger(0);

        serviceCall.execute(
                (result, failure) -> {
                    resultRef.set(result);
                    callbackCount.incrementAndGet();
                    latch.countDown();
                });
        verify(mContext).bindService(any(Intent.class), connectionCaptor.capture(), anyInt());
        connectionCaptor.getValue().onServiceConnected(TEST_COMPONENT, mBinder);

        assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(resultRef.get()).isEqualTo("Success1");
        assertThat(callbackCount.get()).isEqualTo(1);
        verify(mContext).unbindService(connectionCaptor.getValue());
    }

    @Test
    public void execute_calledTwice_throwsIllegalStateException() {
        TestOneShotServiceCall serviceCall = new TestOneShotServiceCall(mContext, TEST_COMPONENT);

        serviceCall.execute((result, failure) -> {});

        assertThrows(
                IllegalStateException.class,
                () -> {
                    serviceCall.execute((result, failure) -> {});
                });
    }

    private interface ITestService extends IInterface {
        void serviceFoo(Consumer<String> callback) throws RemoteException;
    }

    private class TestOneShotServiceCall extends OneShotServiceCall<ITestService, String> {
        private final ComponentName mComponentName;

        private TestOneShotServiceCall(Context context, ComponentName componentName) {
            super(context);
            mComponentName = componentName;
        }

        private TestOneShotServiceCall(Context context, long timeoutMillis) {
            super(context, timeoutMillis);
            mComponentName = TEST_COMPONENT;
        }

        @Override
        protected void invokeRemoteMethod(ITestService service, Consumer<String> finishCallback)
                throws RemoteException {
            service.serviceFoo(finishCallback);
        }

        @Override
        protected ComponentName getServiceComponentName() {
            return mComponentName;
        }

        @Override
        protected ITestService asInterface(IBinder service) {
            return mMockService;
        }
    }
}
