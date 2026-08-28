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

import android.annotation.NonNull;
import android.annotation.RequiresFlag;
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestConditions;
import android.scheduling.RebootWindow;

import com.android.scheduling.flags.Flags;

import java.time.DateTimeException;
import java.time.LocalTime;

/** Utility class for converting between AIDL/domain objects and Protobuf state representations. */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public final class RebootSchedulerProtoUtils {

    private RebootSchedulerProtoUtils() {}

    /** Converts a {@link RebootWindow} domain object to {@link RebootWindowProto}. */
    @NonNull
    public static RebootWindowProto toRebootWindowProto(@NonNull RebootWindow window) {
        LocalTime startTime = window.getStartTime();
        LocalTime endTime = window.getEndTime();
        return RebootWindowProto.newBuilder()
                .setStartTime(
                        LocalTimeProto.newBuilder()
                                .setHour(startTime.getHour())
                                .setMinute(startTime.getMinute()))
                .setEndTime(
                        LocalTimeProto.newBuilder()
                                .setHour(endTime.getHour())
                                .setMinute(endTime.getMinute()))
                .build();
    }

    /**
     * Converts a {@link RebootWindowProto} to {@link RebootWindow} domain object.
     *
     * @throws IllegalArgumentException if proto is missing start/end times, or has invalid time
     *     values.
     */
    @NonNull
    public static RebootWindow toRebootWindow(@NonNull RebootWindowProto proto) {
        if (!proto.hasStartTime() || !proto.hasEndTime()) {
            throw new IllegalArgumentException("RebootWindowProto must have start and end times");
        }
        try {
            LocalTime startTime =
                    LocalTime.of(proto.getStartTime().getHour(), proto.getStartTime().getMinute());
            LocalTime endTime =
                    LocalTime.of(proto.getEndTime().getHour(), proto.getEndTime().getMinute());
            return new RebootWindow(startTime, endTime);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("Invalid start/end time in RebootWindowProto", e);
        }
    }

    /**
     * Converts a {@link RebootRequest} domain object to {@link RebootRequestProto}.
     *
     * @throws IllegalArgumentException if the request has an invalid mechanism, mode, or urgency.
     */
    @NonNull
    public static RebootRequestProto toRebootRequestProto(@NonNull RebootRequest request) {
        RebootClientIdProto.Builder clientBuilder =
                RebootClientIdProto.newBuilder()
                        .setUid(request.clientId.uid)
                        .setPackageName(
                                request.clientId.packageName == null
                                        ? ""
                                        : request.clientId.packageName);
        if (request.clientId.submoduleTag != null) {
            clientBuilder.setTag(request.clientId.submoduleTag);
        }

        RebootRequestProto.Builder builder =
                RebootRequestProto.newBuilder()
                        .setClientId(clientBuilder)
                        .setTimestampSeconds(request.timestampSeconds)
                        .setDelaySeconds(request.delaySeconds)
                        .setRequiresPreRebootNotification(request.requiresPreRebootNotification);
        RebootRequestMechanismProto mechanismProto =
                RebootRequestMechanismProto.forNumber(request.mechanism);
        if (mechanismProto == null) {
            throw new IllegalArgumentException("Invalid mechanism value: " + request.mechanism);
        }
        builder.setMechanism(mechanismProto);

        RebootRequestModeProto modeProto = RebootRequestModeProto.forNumber(request.mode);
        if (modeProto == null) {
            throw new IllegalArgumentException("Invalid mode value: " + request.mode);
        }
        builder.setMode(modeProto);

        RebootRequestUrgencyProto urgencyProto =
                RebootRequestUrgencyProto.forNumber(request.urgency);
        if (urgencyProto == null) {
            throw new IllegalArgumentException("Invalid urgency value: " + request.urgency);
        }
        builder.setUrgency(urgencyProto);

        if (request.reason != null) {
            builder.setReason(request.reason);
        }

        if (request.conditions != null) {
            builder.setConditions(
                    RebootRequestConditionsProto.newBuilder()
                            .setIsChargingRequired(request.conditions.isChargingRequired)
                            .setMinimumSpaceBytes(request.conditions.minimumSpaceBytes)
                            .setMinimumBatteryPercentage(
                                    request.conditions.minimumBatteryPercentage));
        }

        return builder.build();
    }

    /** Converts a {@link RebootRequestProto} to {@link RebootRequest} domain object. */
    @NonNull
    public static RebootRequest toRebootRequest(@NonNull RebootRequestProto proto) {
        RebootRequest request = new RebootRequest();

        RebootClientId clientId = new RebootClientId();
        clientId.uid = proto.getClientId().getUid();
        clientId.packageName = proto.getClientId().getPackageName();
        if (proto.getClientId().hasTag()) {
            clientId.submoduleTag = proto.getClientId().getTag();
        }
        request.clientId = clientId;

        request.timestampSeconds = proto.getTimestampSeconds();
        request.delaySeconds = proto.getDelaySeconds();
        request.reason = proto.hasReason() ? proto.getReason() : null;
        request.requiresPreRebootNotification = proto.getRequiresPreRebootNotification();
        request.mechanism = proto.getMechanismValue();
        request.mode = proto.getModeValue();
        request.urgency = proto.getUrgencyValue();

        if (proto.hasConditions()) {
            RebootRequestConditions conditions = new RebootRequestConditions();
            conditions.isChargingRequired = proto.getConditions().getIsChargingRequired();
            conditions.minimumSpaceBytes = proto.getConditions().getMinimumSpaceBytes();
            conditions.minimumBatteryPercentage =
                    proto.getConditions().getMinimumBatteryPercentage();
            request.conditions = conditions;
        }

        return request;
    }
}
