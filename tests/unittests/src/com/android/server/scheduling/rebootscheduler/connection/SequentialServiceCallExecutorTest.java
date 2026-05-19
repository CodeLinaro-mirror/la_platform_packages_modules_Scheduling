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

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import org.junit.Before;
import org.junit.Test;
import org.mockito.InOrder;

import java.util.Arrays;
import java.util.Collections;

public class SequentialServiceCallExecutorTest {

    private SequentialServiceCallExecutor.Callback<String> mMockCallback;

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() {
        mMockCallback = mock(SequentialServiceCallExecutor.Callback.class);
    }

    @Test
    public void executeAll_emptyList_callsOnSequenceCompleted() {
        SequentialServiceCallExecutor<Object, String> executor =
                new SequentialServiceCallExecutor<>(Collections.emptyList(), mMockCallback);

        executor.executeAll();

        verify(mMockCallback).onSequenceCompleted();
        verifyNoMoreInteractions(mMockCallback);
    }

    @Test
    public void executeAll_calledTwice_throwsIllegalStateException() {
        SequentialServiceCallExecutor<Object, String> executor =
                new SequentialServiceCallExecutor<>(Collections.emptyList(), mMockCallback);

        executor.executeAll();

        assertThrows(IllegalStateException.class, executor::executeAll);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void executeAll_allSuccess_callsOnServiceCallSuccessAndOnSequenceCompleted() {
        when(mMockCallback.onServiceCallSuccess(anyInt(), any())).thenReturn(true);
        OneShotServiceCall<Object, String> call1 = mock(OneShotServiceCall.class);
        OneShotServiceCall<Object, String> call2 = mock(OneShotServiceCall.class);
        doAnswer(
                        invocation -> {
                            OneShotServiceCall.Callback<String> callback =
                                    invocation.getArgument(0);
                            callback.onFinished("Result1", OneShotServiceCall.FAILURE_TYPE_NONE);
                            return null;
                        })
                .when(call1)
                .execute(any());

        doAnswer(
                        invocation -> {
                            OneShotServiceCall.Callback<String> callback =
                                    invocation.getArgument(0);
                            callback.onFinished("Result2", OneShotServiceCall.FAILURE_TYPE_NONE);
                            return null;
                        })
                .when(call2)
                .execute(any());
        SequentialServiceCallExecutor<Object, String> executor =
                new SequentialServiceCallExecutor<>(Arrays.asList(call1, call2), mMockCallback);

        executor.executeAll();

        InOrder inOrder = inOrder(call1, call2, mMockCallback);
        inOrder.verify(call1).execute(any());
        inOrder.verify(mMockCallback).onServiceCallSuccess(0, "Result1");
        inOrder.verify(call2).execute(any());
        inOrder.verify(mMockCallback).onServiceCallSuccess(1, "Result2");
        inOrder.verify(mMockCallback).onSequenceCompleted();
        verifyNoMoreInteractions(mMockCallback);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void executeAll_onServiceCallSuccessReturnsFalse_stops() {
        when(mMockCallback.onServiceCallSuccess(anyInt(), any())).thenReturn(false);
        OneShotServiceCall<Object, String> call1 = mock(OneShotServiceCall.class);
        OneShotServiceCall<Object, String> call2 = mock(OneShotServiceCall.class);
        doAnswer(
                        invocation -> {
                            OneShotServiceCall.Callback<String> callback =
                                    invocation.getArgument(0);
                            callback.onFinished("Result1", OneShotServiceCall.FAILURE_TYPE_NONE);
                            return null;
                        })
                .when(call1)
                .execute(any());
        SequentialServiceCallExecutor<Object, String> executor =
                new SequentialServiceCallExecutor<>(Arrays.asList(call1, call2), mMockCallback);

        executor.executeAll();

        InOrder inOrder = inOrder(call1, call2, mMockCallback);
        inOrder.verify(call1).execute(any());
        inOrder.verify(mMockCallback).onServiceCallSuccess(0, "Result1");
        inOrder.verify(mMockCallback).onSequenceCompleted();
        verifyNoInteractions(call2);
        verifyNoMoreInteractions(mMockCallback);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void executeAll_oneFails_callsOnServiceCallFailedAndStops() {
        when(mMockCallback.onServiceCallSuccess(anyInt(), any())).thenReturn(true);
        when(mMockCallback.onServiceCallFailed(anyInt(), anyInt())).thenReturn(false);
        OneShotServiceCall<Object, String> call1 = mock(OneShotServiceCall.class);
        OneShotServiceCall<Object, String> call2 = mock(OneShotServiceCall.class);
        OneShotServiceCall<Object, String> call3 = mock(OneShotServiceCall.class);
        doAnswer(
                        invocation -> {
                            OneShotServiceCall.Callback<String> callback =
                                    invocation.getArgument(0);
                            callback.onFinished("Result1", OneShotServiceCall.FAILURE_TYPE_NONE);
                            return null;
                        })
                .when(call1)
                .execute(any());

        doAnswer(
                        invocation -> {
                            OneShotServiceCall.Callback<String> callback =
                                    invocation.getArgument(0);
                            callback.onFinished(null, OneShotServiceCall.FAILURE_TYPE_UNAUTHORIZED);
                            return null;
                        })
                .when(call2)
                .execute(any());
        SequentialServiceCallExecutor<Object, String> executor =
                new SequentialServiceCallExecutor<>(
                        Arrays.asList(call1, call2, call3), mMockCallback);

        executor.executeAll();

        InOrder inOrder = inOrder(call1, call2, call3, mMockCallback);
        inOrder.verify(call1).execute(any());
        inOrder.verify(mMockCallback).onServiceCallSuccess(0, "Result1");
        inOrder.verify(call2).execute(any());
        inOrder.verify(mMockCallback)
                .onServiceCallFailed(1, OneShotServiceCall.FAILURE_TYPE_UNAUTHORIZED);
        inOrder.verify(mMockCallback).onSequenceCompleted();
        verifyNoInteractions(call3);
        verifyNoMoreInteractions(mMockCallback);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void executeAll_oneFails_onServiceCallFailedReturnsTrue_continues() {
        when(mMockCallback.onServiceCallSuccess(anyInt(), any())).thenReturn(true);
        when(mMockCallback.onServiceCallFailed(anyInt(), anyInt())).thenReturn(true);
        OneShotServiceCall<Object, String> call1 = mock(OneShotServiceCall.class);
        OneShotServiceCall<Object, String> call2 = mock(OneShotServiceCall.class);
        OneShotServiceCall<Object, String> call3 = mock(OneShotServiceCall.class);
        doAnswer(
                        invocation -> {
                            OneShotServiceCall.Callback<String> callback =
                                    invocation.getArgument(0);
                            callback.onFinished("Result1", OneShotServiceCall.FAILURE_TYPE_NONE);
                            return null;
                        })
                .when(call1)
                .execute(any());

        doAnswer(
                        invocation -> {
                            OneShotServiceCall.Callback<String> callback =
                                    invocation.getArgument(0);
                            callback.onFinished(null, OneShotServiceCall.FAILURE_TYPE_UNAUTHORIZED);
                            return null;
                        })
                .when(call2)
                .execute(any());

        doAnswer(
                        invocation -> {
                            OneShotServiceCall.Callback<String> callback =
                                    invocation.getArgument(0);
                            callback.onFinished("Result3", OneShotServiceCall.FAILURE_TYPE_NONE);
                            return null;
                        })
                .when(call3)
                .execute(any());
        SequentialServiceCallExecutor<Object, String> executor =
                new SequentialServiceCallExecutor<>(
                        Arrays.asList(call1, call2, call3), mMockCallback);

        executor.executeAll();

        InOrder inOrder = inOrder(call1, call2, call3, mMockCallback);
        inOrder.verify(call1).execute(any());
        inOrder.verify(mMockCallback).onServiceCallSuccess(0, "Result1");
        inOrder.verify(call2).execute(any());
        inOrder.verify(mMockCallback)
                .onServiceCallFailed(1, OneShotServiceCall.FAILURE_TYPE_UNAUTHORIZED);
        inOrder.verify(call3).execute(any());
        inOrder.verify(mMockCallback).onServiceCallSuccess(2, "Result3");
        inOrder.verify(mMockCallback).onSequenceCompleted();
        verifyNoMoreInteractions(mMockCallback);
    }
}
