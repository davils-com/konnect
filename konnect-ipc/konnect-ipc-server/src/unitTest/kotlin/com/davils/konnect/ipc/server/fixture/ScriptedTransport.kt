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

package com.davils.konnect.ipc.server.fixture

import com.davils.konnect.ipc.core.access.IpcAccess
import com.davils.konnect.ipc.core.access.IpcUser
import com.davils.konnect.ipc.core.address.IpcAddress
import com.davils.konnect.ipc.server.transport.ListenLog
import com.davils.konnect.ipc.server.transport.ListenOutcome
import com.davils.konnect.ipc.server.transport.ListenTransport

internal class ScriptedTransport(
    private val listening: (ListenLog) -> ListenOutcome = { ListenOutcome.Listening(ScriptedListener()) },
    override val currentUser: IpcUser? = ALICE,
) : ListenTransport {
    var listens: Int = 0
        private set

    override suspend fun listen(
        address: IpcAddress,
        access: IpcAccess,
        bufferSize: Int,
        log: ListenLog,
    ): ListenOutcome {
        listens += 1
        return listening(log)
    }
}
