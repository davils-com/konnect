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

@file:OptIn(DavilsInternal::class)

package com.davils.konnect.ipc.core.transport.windows

import com.davils.konnect.ipc.core.Limits
import com.davils.konnect.ipc.core.access.IpcPeer
import com.davils.konnect.ipc.core.access.IpcUser
import com.davils.konnect.ipc.core.transport.NativeResult
import com.davils.kore.core.annotation.DavilsInternal

private const val ADMINISTRATORS: String = "S-1-5-32-544"
private const val SYSTEM: String = "S-1-5-18"
private val privilegedOwners: Set<String> = setOf(ADMINISTRATORS, SYSTEM)

/**
 * Reads who runs a process on the other side of a pipe, and who runs this process.
 *
 * A user whose security identifier cannot be read, does not fit [Limits.MAX_SID_LENGTH] or is not a security
 * identifier is unknown.
 *
 * @param api the identity operations of the pipes.
 * @param currentProcessId the identifier of this process.
 * @since 1.0.0
 */
@DavilsInternal
public class PipeIdentity(private val api: PipeIdentityApi, private val currentProcessId: Long) {
    /**
     * Reads the user this process runs as.
     *
     * @return the user, or `null` if it cannot be read.
     * @since 1.0.0
     */
    public fun currentUser(): IpcUser.WindowsSid? = sidOf(currentProcessId)

    /**
     * Reads the client of the server pipe [handle].
     *
     * The user is the one of the process that opened the pipe. Only the users the security descriptor of the pipe
     * admits can open it; which of several it was relies on the process still running when it is read.
     *
     * @param handle the server end of a connected pipe.
     * @return the client, or [IpcPeer.UNKNOWN] if its process cannot be read.
     * @since 1.0.0
     */
    public fun client(handle: Long): IpcPeer = peerOf(api.clientProcessId(handle))

    /**
     * Reads the server of the client pipe [handle].
     *
     * Windows gives the identifier of a process that ended to a later one, so a process that created the pipe, handed
     * it on and ended could pass for the user of an unrelated process. Since 2.2.0 the user is therefore only known
     * when the pipe belongs to the same user, or to the administrators or the system, whose pipes no other user can
     * create.
     *
     * @param handle the client end of a connected pipe.
     * @return the server, without a user if the owner of the pipe cannot be read or is somebody else, or
     *   [IpcPeer.UNKNOWN] if its process cannot be read.
     * @since 1.0.0
     */
    public fun server(handle: Long): IpcPeer {
        val peer = peerOf(api.serverProcessId(handle))
        val owner = sidFrom { characters -> api.pipeOwnerSid(handle, characters) }
        val isOwned = owner != null && (owner == peer.user || owner.value in privilegedOwners)
        if (isOwned) return peer
        return IpcPeer(user = null, processId = peer.processId)
    }

    private fun peerOf(result: NativeResult): IpcPeer {
        if (!result.isSuccess) return IpcPeer.UNKNOWN
        val processId = result.value
        return IpcPeer(user = sidOf(processId), processId = processId)
    }

    private fun sidOf(processId: Long): IpcUser.WindowsSid? =
        sidFrom { characters -> api.processUserSid(processId, characters) }

    private fun sidFrom(read: (CharArray) -> NativeResult): IpcUser.WindowsSid? {
        val characters = CharArray(Limits.MAX_SID_LENGTH)
        val length = read(characters)
        val isReadable = length.isSuccess && length.value in 1..Limits.MAX_SID_LENGTH
        if (!isReadable) return null
        val text = characters.concatToString(startIndex = 0, endIndex = length.value.toInt())
        return text.takeIf(IpcUser.WindowsSid::isValid)?.let(IpcUser::WindowsSid)
    }
}
