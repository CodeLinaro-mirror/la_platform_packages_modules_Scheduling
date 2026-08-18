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

import android.annotation.RequiresFlag;
import android.scheduling.RebootClientId;
import android.scheduling.RebootRequest;
import android.scheduling.RebootRequestConditions;
import android.scheduling.RebootRequestMechanism;
import android.scheduling.RebootRequestMode;
import android.scheduling.RebootRequestUrgency;
import android.scheduling.UnifiedRebootWindow;

import com.android.modules.utils.BasicShellCommandHandler;
import com.android.scheduling.flags.Flags;
import com.android.server.scheduling.RebootReadinessManagerService;

import java.io.PrintWriter;

/**
 * Encapsulates the logic for executing reboot scheduler-related shell commands.
 *
 * <p>This class parses command-line arguments and interfaces directly with the {@link
 * RebootScheduler} to schedule or cancel reboots for testing and administrative purposes.
 */
@RequiresFlag(Flags.FLAG_ENABLE_REBOOT_SCHEDULER_IMPLEMENTATION)
public final class RebootSchedulerShellCommands {

    private final RebootScheduler mRebootScheduler;
    private final BasicShellCommandHandler mCommandHandler;

    /**
     * Constructs a new {@link RebootSchedulerShellCommands} instance.
     *
     * @param service the {@link RebootReadinessManagerService} used to access the underlying {@link
     *     RebootScheduler}
     * @param commandHandler the {@link BasicShellCommandHandler} used to parse shell arguments and
     *     manage output streams
     */
    public RebootSchedulerShellCommands(
            RebootReadinessManagerService service, BasicShellCommandHandler commandHandler) {
        mRebootScheduler = service.getRebootScheduler();
        mCommandHandler = commandHandler;
    }

    /**
     * Executes the {@code schedule-reboot} shell command.
     *
     * <p>Parses the command-line arguments to construct a {@link RebootRequest} with the provided
     * or default parameters, and delegates the scheduling to the {@link RebootScheduler}. Prints
     * the scheduled request details to standard output on success.
     *
     * @return 0 if the command executed successfully, or -1 if an error occurred
     */
    public int runScheduleReboot() {
        RebootRequest request = new RebootRequest();
        request.clientId = new RebootClientId();
        request.conditions = new RebootRequestConditions();

        request.reason = null;
        request.delaySeconds = 0;
        request.requiresPreRebootNotification = false;
        request.mechanism = RebootRequestMechanism.RESUME_ON_REBOOT;
        request.mode = RebootRequestMode.WITHIN_WINDOW;
        request.urgency = RebootRequestUrgency.NORMAL;
        request.conditions.isChargingRequired = false;
        request.conditions.minimumSpaceBytes = 0L;
        request.conditions.minimumBatteryPercentage = 20;

        String argument;
        try {
            while ((argument = getNextArg()) != null) {
                switch (argument) {
                    case "--client-package" -> {
                        request.clientId.packageName = getNextArgRequired();
                    }
                    case "--client-tag" -> {
                        request.clientId.submoduleTag = getNextArgRequired();
                    }
                    case "--reason" -> {
                        request.reason = getNextArgRequired();
                    }
                    case "--delay-seconds" -> {
                        request.delaySeconds = Long.parseLong(getNextArgRequired());
                    }
                    case "--requires-pre-reboot-notification" -> {
                        request.requiresPreRebootNotification = true;
                    }
                    case "--mechanism" -> {
                        String mechanismArg = getNextArgRequired();
                        switch (mechanismArg) {
                            case "regular" -> {
                                request.mechanism = RebootRequestMechanism.REGULAR_REBOOT;
                            }
                            case "ror" -> {
                                request.mechanism = RebootRequestMechanism.RESUME_ON_REBOOT;
                            }
                            default -> {
                                throw new Exception("Unknown mechanism: " + mechanismArg);
                            }
                        }
                    }
                    case "--mode" -> {
                        String modeArg = getNextArgRequired();
                        switch (modeArg) {
                            case "immediate" -> {
                                request.mode = RebootRequestMode.IMMEDIATE_WHEN_READY;
                            }
                            case "window" -> {
                                request.mode = RebootRequestMode.WITHIN_WINDOW;
                            }
                            default -> {
                                throw new Exception("Unknown mode: " + modeArg);
                            }
                        }
                    }
                    case "--urgency" -> {
                        String urgencyArg = getNextArgRequired();
                        switch (urgencyArg) {
                            case "normal" -> {
                                request.urgency = RebootRequestUrgency.NORMAL;
                            }
                            case "sensitive" -> {
                                request.urgency = RebootRequestUrgency.SECURITY_SENSITIVE;
                            }
                            case "critical" -> {
                                request.urgency = RebootRequestUrgency.CRITICAL;
                            }
                            default -> {
                                throw new Exception("Unknown urgency: " + urgencyArg);
                            }
                        }
                    }
                    case "--is-charging-required" -> {
                        request.conditions.isChargingRequired = true;
                    }
                    case "--minimum-space-bytes" -> {
                        request.conditions.minimumSpaceBytes = Long.parseLong(getNextArgRequired());
                    }
                    case "--minimum-battery-percentage" -> {
                        request.conditions.minimumBatteryPercentage =
                                Integer.parseInt(getNextArgRequired());
                    }
                    default -> {
                        throw new Exception("Unknown argument: " + argument);
                    }
                }
            }

            if (request.clientId.packageName == null) {
                throw new Exception("Client package name was not specified");
            }

            if (request.reason == null) {
                throw new Exception("Reason was not specified");
            }

            mRebootScheduler.scheduleRebootInternal(request);

            PrintWriter out = getOutPrintWriter();
            out.println("Reboot request successfully scheduled with the following parameters:");
            printRebootRequest(out, request);
        } catch (Exception e) {
            getErrPrintWriter().println("Command[schedule-reboot]: Error: " + e.getMessage());
            return -1;
        }
        return 0;
    }

    /**
     * Executes the {@code cancel-reboot} shell command.
     *
     * <p>Parses the command-line arguments to construct a {@link RebootClientId} and delegates the
     * cancellation to the {@link RebootScheduler}. Prints a confirmation message to standard output
     * on success.
     *
     * @return 0 if the command executed successfully, or -1 if an error occurred
     */
    public int runCancelReboot() {
        String argument;
        RebootClientId clientId = new RebootClientId();
        try {
            while ((argument = getNextArg()) != null) {
                switch (argument) {
                    case "--client-package" -> {
                        clientId.packageName = getNextArgRequired();
                    }
                    case "--client-tag" -> {
                        clientId.submoduleTag = getNextArgRequired();
                    }
                    default -> {
                        throw new Exception("Unknown argument: " + argument);
                    }
                }
            }

            if (clientId.packageName == null) {
                throw new Exception("Client package name was not specified");
            }

            mRebootScheduler.cancelRebootInternal(clientId);

            PrintWriter out = getOutPrintWriter();
            out.println("Reboot request successfully cancelled.");
        } catch (Exception e) {
            getErrPrintWriter().println("Command[cancel-reboot]: Error: " + e.getMessage());
            return -1;
        }
        return 0;
    }

    /**
     * Executes the {@code get-unified-reboot-window} shell command.
     *
     * <p>Retrieves the current unified reboot window from the {@link RebootScheduler} and prints
     * its details to standard output.
     *
     * @return 0 if the command executed successfully, or -1 if an error occurred
     */
    public int runGetUnifiedRebootWindow() {
        try {
            UnifiedRebootWindow window = mRebootScheduler.getUnifiedRebootWindow();
            PrintWriter out = getOutPrintWriter();
            out.println("Unified Reboot Window:");
            out.println("  Start Minute of Day: " + window.startTimeMinutesOfDay);
            out.println("  End Minute of Day: " + window.endTimeMinutesOfDay);

            long startHour = window.startTimeMinutesOfDay / 60;
            long startMinute = window.startTimeMinutesOfDay % 60;
            long endHour = window.endTimeMinutesOfDay / 60;
            long endMinute = window.endTimeMinutesOfDay % 60;

            out.printf(
                    "  Formatted: %02d:%02d - %02d:%02d\n",
                    startHour, startMinute, endHour, endMinute);
        } catch (Exception e) {
            getErrPrintWriter()
                    .println("Command[get-unified-reboot-window]: Error: " + e.getMessage());
            return -1;
        }
        return 0;
    }

    /**
     * Executes the {@code set-unified-reboot-window} shell command.
     *
     * <p>Parses the command-line arguments to construct a {@link UnifiedRebootWindow} and delegates
     * updating to the {@link RebootScheduler}. Prints a confirmation message to standard output on
     * success.
     *
     * @return 0 if the command executed successfully, or -1 if an error occurred
     */
    public int runSetUnifiedRebootWindow() {
        String argument;
        Integer startMinute = null;
        Integer endMinute = null;
        try {
            while ((argument = getNextArg()) != null) {
                switch (argument) {
                    case "--start-minute" -> {
                        startMinute = Integer.parseInt(getNextArgRequired());
                    }
                    case "--end-minute" -> {
                        endMinute = Integer.parseInt(getNextArgRequired());
                    }
                    default -> {
                        throw new Exception("Unknown argument: " + argument);
                    }
                }
            }

            if (startMinute == null || endMinute == null) {
                throw new Exception("Both --start-minute and --end-minute must be specified");
            }

            if (startMinute < 0 || startMinute >= 1440) {
                throw new Exception(
                        "Invalid start minute: " + startMinute + ". Must be in [0, 1439]");
            }

            if (endMinute < 0 || endMinute >= 1440) {
                throw new Exception("Invalid end minute: " + endMinute + ". Must be in [0, 1439]");
            }

            UnifiedRebootWindow window = new UnifiedRebootWindow();
            window.startTimeMinutesOfDay = startMinute;
            window.endTimeMinutesOfDay = endMinute;

            mRebootScheduler.setUnifiedRebootWindow(window);

            PrintWriter out = getOutPrintWriter();
            out.println("Unified Reboot Window successfully updated.");
        } catch (Exception e) {
            getErrPrintWriter()
                    .println("Command[set-unified-reboot-window]: Error: " + e.getMessage());
            return -1;
        }
        return 0;
    }

    /**
     * Executes the {@code get-scheduled-reboot} shell command.
     *
     * <p>Parses the command-line arguments to construct a {@link RebootClientId} and delegates the
     * retrieval to the {@link RebootScheduler}. Prints the scheduled request details to standard
     * output on success, or a message indicating no reboot is scheduled.
     *
     * @return 0 if the command executed successfully, or -1 if an error occurred
     */
    public int runGetScheduledReboot() {
        String argument;
        RebootClientId clientId = new RebootClientId();
        try {
            while ((argument = getNextArg()) != null) {
                switch (argument) {
                    case "--client-package" -> {
                        clientId.packageName = getNextArgRequired();
                    }
                    case "--client-tag" -> {
                        clientId.submoduleTag = getNextArgRequired();
                    }
                    default -> {
                        throw new Exception("Unknown argument: " + argument);
                    }
                }
            }

            if (clientId.packageName == null) {
                throw new Exception("Client package name was not specified");
            }

            RebootRequest request = mRebootScheduler.getScheduledRebootInternal(clientId);

            PrintWriter out = getOutPrintWriter();
            if (request == null) {
                out.println("No scheduled reboot found for client: " + clientId.packageName);
            } else {
                out.println("Scheduled reboot found with the following parameters:");
                printRebootRequest(out, request);
            }
        } catch (Exception e) {
            getErrPrintWriter().println("Command[get-scheduled-reboot]: Error: " + e.getMessage());
            return -1;
        }
        return 0;
    }

    /**
     * Prints the help text for the reboot scheduler commands.
     *
     * @param pw the {@link PrintWriter} to print the help text to
     * @param indentSpaces the number of spaces to use for the baseline indentation
     */
    public void onHelp(PrintWriter pw, int indentSpaces) {
        String indent = " ".repeat(indentSpaces);

        pw.println(
                indent + "schedule-reboot --client-package <PACKAGE> --reason <REASON> [options]:");
        pw.println(indent + "    Schedules a system reboot. Available options:");
        pw.println(indent + "    [--client-tag <TAG>] [--delay-seconds <SECONDS>]");
        pw.println(indent + "    [--requires-pre-reboot-notification] [--mechanism <regular|ror>]");
        pw.println(
                indent
                        + "    [--mode <immediate|window>] "
                        + "[--urgency <normal|sensitive|critical>]");
        pw.println(indent + "    [--is-charging-required]");
        pw.println(
                indent
                        + "    [--minimum-space-bytes <BYTES>] [--minimum-battery-percentage"
                        + " <PERCENTAGE>]");
        pw.println(indent + "cancel-reboot --client-package <PACKAGE> [--client-tag <TAG>]:");
        pw.println(indent + "    Cancels a previously scheduled reboot.");
        pw.println(indent + "get-unified-reboot-window:");
        pw.println(indent + "    Prints the current unified reboot window.");
        pw.println(
                indent
                        + "set-unified-reboot-window --start-minute <MINUTE> --end-minute"
                        + " <MINUTE>:");
        pw.println(indent + "    Sets the unified reboot window (minutes since midnight).");
        pw.println(
                indent + "get-scheduled-reboot --client-package <PACKAGE> [--client-tag <TAG>]:");
        pw.println(indent + "    Retrieves details of a previously scheduled reboot.");
    }

    private String getNextArg() {
        return mCommandHandler.getNextArg();
    }

    private String getNextArgRequired() {
        return mCommandHandler.getNextArgRequired();
    }

    private PrintWriter getErrPrintWriter() {
        return mCommandHandler.getErrPrintWriter();
    }

    private PrintWriter getOutPrintWriter() {
        return mCommandHandler.getOutPrintWriter();
    }

    private void printRebootRequest(PrintWriter out, RebootRequest request) {
        out.println("  Client Package: " + request.clientId.packageName);
        out.println("  Client Tag: " + request.clientId.submoduleTag);
        out.println("  Reason: " + request.reason);
        out.println("  Delay Seconds: " + request.delaySeconds);
        out.println("  Requires Pre-reboot Notification: " + request.requiresPreRebootNotification);
        out.println(
                "  Mechanism: "
                        + (request.mechanism == RebootRequestMechanism.REGULAR_REBOOT
                                ? "regular"
                                : "ror"));
        out.println(
                "  Mode: "
                        + (request.mode == RebootRequestMode.IMMEDIATE_WHEN_READY
                                ? "immediate"
                                : "window"));
        out.println(
                "  Urgency: "
                        + (request.urgency == RebootRequestUrgency.CRITICAL
                                ? "critical"
                                : request.urgency == RebootRequestUrgency.SECURITY_SENSITIVE
                                        ? "sensitive"
                                        : "normal"));
        out.println("  Is Charging Required: " + request.conditions.isChargingRequired);
        out.println("  Minimum Space Bytes: " + request.conditions.minimumSpaceBytes);
        out.println("  Minimum Battery Percentage: " + request.conditions.minimumBatteryPercentage);
    }
}
