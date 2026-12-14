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

package com.davils.konnect.ipc.core.transport.unix

import com.davils.katalog.files.FilePath
import com.davils.katalog.files.Permissions
import com.davils.katalog.files.toNioPath
import com.davils.kore.core.annotation.DavilsInternal
import com.davils.kore.core.annotation.DavilsPlatformBinding
import java.net.BindException
import java.net.ConnectException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission

private const val IN_USE: String = "another socket holds the path"
private const val REFUSED: String = "no socket listens at the path"
private const val HIGHEST_BIT: Int = 8

@DavilsPlatformBinding
internal object JdkUnixSocketApi : UnixSocketApi {
    override fun exists(path: FilePath): Boolean = Files.exists(path.toNioPath())

    override fun isWritable(path: FilePath): Boolean = Files.isWritable(path.toNioPath())

    override fun createDirectories(path: FilePath) {
        Files.createDirectories(path.toNioPath())
    }

    override fun owner(path: FilePath): String {
        val owner = Files.getOwner(path.toNioPath())
        return owner.name
    }

    override fun restrict(path: FilePath, permissions: Permissions) {
        Files.setPosixFilePermissions(path.toNioPath(), permissions.toPosix())
    }

    override fun delete(path: FilePath) {
        Files.deleteIfExists(path.toNioPath())
    }

    override fun move(source: FilePath, target: FilePath) {
        Files.move(source.toNioPath(), target.toNioPath(), StandardCopyOption.ATOMIC_MOVE)
    }

    override fun bind(path: FilePath): UnixServerSocket {
        val channel = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
        try {
            channel.bind(UnixDomainSocketAddress.of(path.toNioPath()))
        } catch (_: BindException) {
            channel.close()
            throw AddressInUseException(IN_USE)
        }
        return JdkUnixServerSocket(channel)
    }

    override fun connect(path: FilePath): UnixSocket {
        val address = UnixDomainSocketAddress.of(path.toNioPath())
        val channel = try {
            SocketChannel.open(address)
        } catch (_: ConnectException) {
            throw ConnectionRefusedException(REFUSED)
        }
        return JdkUnixSocket(channel)
    }

    private fun Permissions.toPosix(): Set<PosixFilePermission> {
        val bits = mode
        return PosixFilePermission.entries.filterIndexedTo(mutableSetOf()) { index, _ ->
            bits and (1 shl HIGHEST_BIT - index) != 0
        }
    }
}
