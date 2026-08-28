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

import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestConditions;
import android.scheduling.RebootWindow;

import androidx.test.filters.SmallTest;

import org.junit.Test;

import java.time.LocalTime;

/** Unit tests for {@link RebootSchedulerProtoUtils}. */
@SmallTest
public class RebootSchedulerProtoUtilsTest {

    @Test
    public void testProtoConversion_IsLossless() {
        RebootClientId clientId = new RebootClientId();
        clientId.uid = 10100;
        clientId.packageName = "com.test.app";
        clientId.submoduleTag = "test_tag";

        RebootRequestConditions conditions = new RebootRequestConditions();
        conditions.isChargingRequired = true;
        conditions.minimumSpaceBytes = 1024L * 1024L * 100L; // 100 MB
        conditions.minimumBatteryPercentage = 20;

        RebootRequest expected = new RebootRequest();
        expected.clientId = clientId;
        expected.timestampSeconds = 1600000000L;
        expected.delaySeconds = 3600;
        expected.reason = "test_reason";
        expected.requiresPreRebootNotification = true;
        expected.mechanism = 1;
        expected.mode = 1;
        expected.conditions = conditions;
        expected.urgency = 1;

        RebootRequestProto proto = RebootSchedulerProtoUtils.toRebootRequestProto(expected);
        RebootRequest actual = RebootSchedulerProtoUtils.toRebootRequest(proto);

        assertThat(actual).isNotNull();
        assertThat(actual.clientId.uid).isEqualTo(expected.clientId.uid);
        assertThat(actual.clientId.packageName).isEqualTo(expected.clientId.packageName);
        assertThat(actual.clientId.submoduleTag).isEqualTo(expected.clientId.submoduleTag);

        assertThat(actual.timestampSeconds).isEqualTo(expected.timestampSeconds);
        assertThat(actual.delaySeconds).isEqualTo(expected.delaySeconds);
        assertThat(actual.reason).isEqualTo(expected.reason);
        assertThat(actual.requiresPreRebootNotification)
                .isEqualTo(expected.requiresPreRebootNotification);
        assertThat(actual.mechanism).isEqualTo(expected.mechanism);
        assertThat(actual.mode).isEqualTo(expected.mode);
        assertThat(actual.urgency).isEqualTo(expected.urgency);

        assertThat(actual.conditions).isNotNull();
        assertThat(actual.conditions.isChargingRequired)
                .isEqualTo(expected.conditions.isChargingRequired);
        assertThat(actual.conditions.minimumSpaceBytes)
                .isEqualTo(expected.conditions.minimumSpaceBytes);
        assertThat(actual.conditions.minimumBatteryPercentage)
                .isEqualTo(expected.conditions.minimumBatteryPercentage);
    }

    @Test
    public void testRebootWindowProto_IsLossless() {
        RebootWindow expected = new RebootWindow(LocalTime.of(2, 30), LocalTime.of(4, 45));

        RebootWindowProto proto = RebootSchedulerProtoUtils.toRebootWindowProto(expected);
        RebootWindow actual = RebootSchedulerProtoUtils.toRebootWindow(proto);

        assertThat(actual).isNotNull();
        assertThat(actual.getStartTime()).isEqualTo(expected.getStartTime());
        assertThat(actual.getEndTime()).isEqualTo(expected.getEndTime());
    }

    @Test
    public void testProtoConversion_NullOptionalFields_IsLossless() {
        RebootClientId clientId = new RebootClientId();
        clientId.uid = 1000;
        clientId.packageName = "com.test.minimal";

        RebootRequest expected = new RebootRequest();
        expected.clientId = clientId;
        expected.timestampSeconds = 123456789L;

        RebootRequestProto proto = RebootSchedulerProtoUtils.toRebootRequestProto(expected);
        RebootRequest actual = RebootSchedulerProtoUtils.toRebootRequest(proto);

        assertThat(actual).isNotNull();
        assertThat(actual.clientId.uid).isEqualTo(1000);
        assertThat(actual.clientId.packageName).isEqualTo("com.test.minimal");
        assertThat(actual.clientId.submoduleTag).isNull();
        assertThat(actual.reason).isNull();
        assertThat(actual.conditions).isNull();
    }

    @Test
    public void testToRebootRequestProto_InvalidMechanism_ThrowsIllegalArgumentException() {
        RebootClientId clientId = new RebootClientId();
        clientId.uid = 1000;
        clientId.packageName = "com.test";

        RebootRequest request = new RebootRequest();
        request.clientId = clientId;
        request.mechanism = 999;

        assertThrows(
                IllegalArgumentException.class,
                () -> RebootSchedulerProtoUtils.toRebootRequestProto(request));
    }

    @Test
    public void testToRebootRequestProto_InvalidMode_ThrowsIllegalArgumentException() {
        RebootClientId clientId = new RebootClientId();
        clientId.uid = 1000;
        clientId.packageName = "com.test";

        RebootRequest request = new RebootRequest();
        request.clientId = clientId;
        request.mode = 999;

        assertThrows(
                IllegalArgumentException.class,
                () -> RebootSchedulerProtoUtils.toRebootRequestProto(request));
    }

    @Test
    public void testToRebootRequestProto_InvalidUrgency_ThrowsIllegalArgumentException() {
        RebootClientId clientId = new RebootClientId();
        clientId.uid = 1000;
        clientId.packageName = "com.test";

        RebootRequest request = new RebootRequest();
        request.clientId = clientId;
        request.urgency = 999;

        assertThrows(
                IllegalArgumentException.class,
                () -> RebootSchedulerProtoUtils.toRebootRequestProto(request));
    }

    @Test
    public void testToRebootWindow_MissingStartTime_ThrowsIllegalArgumentException() {
        RebootWindowProto proto =
                RebootWindowProto.newBuilder()
                        .setEndTime(LocalTimeProto.newBuilder().setHour(4).setMinute(0))
                        .build();

        assertThrows(
                IllegalArgumentException.class,
                () -> RebootSchedulerProtoUtils.toRebootWindow(proto));
    }

    @Test
    public void testToRebootWindow_MissingEndTime_ThrowsIllegalArgumentException() {
        RebootWindowProto proto =
                RebootWindowProto.newBuilder()
                        .setStartTime(LocalTimeProto.newBuilder().setHour(2).setMinute(0))
                        .build();

        assertThrows(
                IllegalArgumentException.class,
                () -> RebootSchedulerProtoUtils.toRebootWindow(proto));
    }

    @Test
    public void testToRebootWindow_InvalidHour_ThrowsIllegalArgumentException() {
        RebootWindowProto proto =
                RebootWindowProto.newBuilder()
                        .setStartTime(LocalTimeProto.newBuilder().setHour(25).setMinute(0))
                        .setEndTime(LocalTimeProto.newBuilder().setHour(4).setMinute(0))
                        .build();

        assertThrows(
                IllegalArgumentException.class,
                () -> RebootSchedulerProtoUtils.toRebootWindow(proto));
    }
}
