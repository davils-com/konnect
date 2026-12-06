/*
 * Copyright 2026 Davils
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.davils.konnect.ipc.core.telemetry

import com.davils.kollect.core.MeterRegistry
import com.davils.kollect.core.trace.Tracer
import com.davils.konfetti.core.EventBus
import com.davils.konnect.ipc.core.log.IpcLogging
import com.davils.kore.core.validation.Validatable
import com.davils.kore.core.validation.ValidationScope
import com.davils.kore.kheck.Logger

/**
 * Where the clients and servers of Konnect report what they do: the meter registry, the event bus, the tracer and,
 * since 2.0.0, the kheck logger of [logging].
 *
 * Telemetry holds no state of its own, so one instance can serve every client and server of an application. Without
 * a meter registry nothing is counted, without an event bus nothing is published, the [Tracer.None] tracer traces
 * nothing and [IpcLogging.None] logs nothing. Instances are immutable and safe to share between threads.
 *
 * @since 1.0.0
 */
public class IpcTelemetry internal constructor(builder: IpcTelemetryBuilder) : Validatable {
    /**
     * The meter registry the meters of a client or server are recorded in, or `null` for none.
     *
     * @since 1.0.0
     */
    public val meters: MeterRegistry? = builder.meters

    /**
     * The event bus the events of a client or server are published on, or `null` for none.
     *
     * @since 1.0.0
     */
    public val events: EventBus? = builder.events

    /**
     * The tracer that opens a span for every connection that is made or accepted; [Tracer.None] by default.
     *
     * @since 1.0.0
     */
    public val tracer: Tracer = builder.tracer

    /**
     * The logging of a client, a server or an HTTP engine over IPC; [IpcLogging.None] unless the telemetry declares
     * one in [IpcTelemetryBuilder.logging].
     *
     * @since 2.0.0
     */
    public val logging: IpcLogging = builder.logging

    /**
     * Checks nothing: every part of the telemetry is valid on its own.
     *
     * @receiver the validation that collects the violations.
     * @since 2.0.0
     */
    override fun ValidationScope.validate(): Unit = Unit

    /**
     * Shows which parts of the telemetry are set.
     *
     * @return the telemetry as text.
     * @since 1.0.0
     */
    override fun toString(): String =
        "IpcTelemetry(meters=${meters != null}, events=${events != null}, traced=${tracer != Tracer.None}, " +
            "logged=${logging.logger !== Logger.None})"

    /**
     * The telemetry that reports nothing.
     *
     * @since 1.0.0
     */
    public companion object {
        /**
         * The telemetry without a meter registry, without an event bus, with the [Tracer.None] tracer and without
         * logging.
         *
         * @since 1.0.0
         */
        public val None: IpcTelemetry = IpcTelemetry(IpcTelemetryBuilder())
    }
}
