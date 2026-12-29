# Konnect

Konnect is the network library of Davils: strict building blocks for ports, IPv4 and IPv6 addresses, netmasks,
networks, interfaces and ranges in Kotlin on the JVM, on Kotlin/Native and on WebAssembly (`wasmJs`), and local
connections between processes over Unix domain sockets and Windows named pipes on the JVM and on Kotlin/Native, safe to
feed with untrusted input. It is built on [Kore](https://github.com/davils-com/kore) and published under the
[Apache License 2.0](LICENSE).

| Module | Artifact | What it holds |
|---|---|---|
| `konnect-core` | `com.davils:konnect-core` | Ports, port ranges and their categories |
| `konnect-internet-protocol` | `com.davils:konnect-internet-protocol` | IPv4 and IPv6 addresses and their categories, netmasks, networks, interfaces, ranges, address counts and the aggregation of networks |
| `konnect-ipc-core` | `com.davils:konnect-ipc-core` | Local connections: addresses, access, peers, connections, length-prefixed framing and telemetry, over Unix domain sockets and Windows named pipes |
| `konnect-ipc-client` | `com.davils:konnect-ipc-client` | Connecting to a local server and checking who it is, and `IpcHttp`, a Ktor client engine for HTTP/1.1 over the connection |
| `konnect-ipc-server` | `com.davils:konnect-ipc-server` | Binding, accepting and checking peers, `IpcHttpServer`, a Ktor server engine for HTTP/1.1 over the connection, and the tasks that close an IPC server and drain an HTTP engine over IPC in their phases of a shutdown of [Knot](https://github.com/davils-com/knot) |
| `konnect-testing` | `com.davils:konnect-testing` | Documentation addresses, networks and ports for tests, and on the JVM and Kotlin/Native in-memory IPC connections and a scripted connector; keep it out of production class paths |
| `konnect-bom` | `com.davils:konnect-bom` | One version for every Konnect module |

Every module is a Kotlin Multiplatform library for `jvm`, `linuxX64`, `macosArm64` and `mingwX64`, and except the
IPC modules for `wasmJs` as well; `konnect-core` and `konnect-internet-protocol` depend on nothing but `kore-core` at
runtime. The IPC modules take their paths from `katalog-files` of [Katalog](https://github.com/davils-com/katalog)
and the facts of the host from `knot-platform`; they build on Kore, report
through [Kollect](https://github.com/davils-com/kollect) and [Konfetti](https://github.com/davils-com/konfetti), log
through `kore-kheck`, and the client and the server bring Ktor; the server also brings `knot-shutdown` of
[Knot](https://github.com/davils-com/knot) for its shutdown tasks. Konnect is written for Kotlin 2.5 or newer and requires JDK 25 on the JVM.

## Installation

Konnect is published to the Davils repository, not to Maven Central. Declare it for the `com.davils` group only:

```kotlin
// settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        exclusiveContent {
            forRepository { maven("https://repo.davils.com/releases") }
            filter { includeGroupAndSubgroups("com.davils") }
        }
        mavenCentral()
    }
}
```

```kotlin
// build.gradle.kts
dependencies {
    implementation("com.davils:konnect-internet-protocol:2.3.0")
    testImplementation("com.davils:konnect-testing:2.3.0")
}
```

A Maven build imports the BOM, which manages the JVM artifact of every module:

```xml
<!-- pom.xml -->
<repositories>
    <repository>
        <id>davils</id>
        <url>https://repo.davils.com/releases</url>
    </repository>
</repositories>

<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>com.davils</groupId>
            <artifactId>konnect-bom</artifactId>
            <version>2.3.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>com.davils</groupId>
        <artifactId>konnect-internet-protocol-jvm</artifactId>
    </dependency>
</dependencies>
```

On Windows, `konnect-ipc-core` needs the native library of its platform on the runtime class path of the JVM; its POM
names none, so no build receives a binary it cannot use:

```kotlin
dependencies {
    implementation("com.davils:konnect-ipc-client:2.3.0")
    runtimeOnly("com.davils:konnect-ipc-core-windows-x86_64:2.3.0")
}
```

Linux and macOS need nothing more; there the JDK reaches Unix domain sockets on its own. On Kotlin/Native nothing
more is needed on any platform: the Unix sockets and the named pipes are written in Kotlin against the system
libraries Kotlin/Native ships.

Snapshots of the `develop` branch are in `https://repo.davils.com/snapshots`. They are neither signed nor attested
and not meant for production.

## Local connections

A server binds an address, checks the user of every peer against its access and hands out a connection; a client
connects and checks the user of the server against its trust before it sends a byte. On Linux and macOS the
connection is a Unix domain socket, bound so that it never exists with wider rights than configured; on Windows it is
a named pipe with a protected DACL that rejects remote clients, reached through a small hardened C++ library that
ships as `com.davils:konnect-ipc-core-windows-x86_64` and `-windows-aarch64`.

```kotlin
val address = IpcAddress.Named(IpcName("agent"))

val server = ipcServer(Dispatchers.IO) {
    this.address = address
    access { allow(IpcUser.UnixUser("deploy")) }
}
server.bind()
val accepted = server.accept()

val client = ipcClient(Dispatchers.IO) { this.address = address }
val connected = client.connect()
```

A connection is a stream of bytes; `IpcFraming.lengthPrefixed()` turns it into a stream of messages for a protocol of
your own. For HTTP, the Ktor engines speak HTTP/1.1 over the same connection, keep connections alive and switch
protocols, and every call knows its peer:

```kotlin
embeddedServer(IpcHttpServer, serverConfig { module { routing { get("/whoami") {
    call.respondText(call.attributes[IpcHttpCallAttributes.peer].toString())
} } } }) { server = ipcServer(Dispatchers.IO) { this.address = address } }.start()

val http = HttpClient(IpcHttp) { engine { connector = ipcClient(Dispatchers.IO) { this.address = address } } }
http.get("http://agent/whoami")
```

Spans, meters and events go to the tracer, the meter registry and the event bus of an `ipcTelemetry { }` handed to
the builder, and log records go to its logger.

## Logging

The IPC modules log to a `Logger` of `com.davils:kore-kheck`, the logging API of
[Kore](https://github.com/davils-com/kore), set in the `logging { }` block of an `ipcTelemetry { }`; the application
takes the logger from its own [kheck](https://github.com/davils-com/kheck) engine. Without it they write nothing.
`konnect-core` and `konnect-internet-protocol` never log.

```kotlin
val telemetry = ipcTelemetry {
    logging {
        logger = applicationLogger
        failures = FailureLogging.Type
    }
}
val server = ipcServer(Dispatchers.IO) {
    this.address = address
    this.telemetry = telemetry
}
```

Every server, client and engine makes one child logger, `server`, `client` or `http`, and writes the lifecycle,
refusals and failures, never a request, a read or a write. A record that can repeat is written at its first, second,
fourth and every further power-of-two occurrence since the server, client or engine was created, with the count:

| Logger | Level | Record |
|---|---|---|
| `server` | Info | The server listens, was closed, or deleted a socket left behind by a server that is gone |
| `server` | Warn | The server could not bind its address, or could not release a part of its socket |
| `server` | Warn | A peer that may not connect was refused, at its first, second, fourth and every power-of-two occurrence |
| `server` | Warn | An accept waits because every connection of `maxConnections` is taken, bounded the same way |
| `server` | Debug | A connection was closed, with its peer and the time it was open |
| `server` | Trace | A peer was accepted |
| `http` (server) | Info | The engine started or stopped, or rejected requests it could not serve, bounded the same way |
| `http` (server) | Info | A connection was closed because its peer did not take a response in time, bounded the same way |
| `http` (server) | Error | The engine could not bind its server |
| `http` (server) | Warn | The engine cancelled the calls still running after its grace period |
| `http` (server) | Warn | An accept failed and is tried again, bounded the same way |
| `http` (server) | Debug | A connection was lost to its transport, bounded the same way |
| `client` | Debug | A connect succeeded, with the server it reached, or failed, with its outcome and bounded the same way |
| `client` | Warn | The client left a server it does not trust, bounded the same way |
| `http` (client) | Warn | The engine could not connect, bounded the same way |
| `http` (client) | Debug | The engine was closed, with the number of idle connections it closed |
| `client.retry` | Warn | The connect retry of kontinuity contained a failing callback, such as an interval function |

Messages are constant; text of a peer or the system, such as the user of a peer, appears only as a field and is cut to
`Limits.MAX_LOGGED_TEXT_LENGTH`. A failure is written by its type; `FailureLogging.Full` adds its message and stack.
A logger that throws changes nothing and is counted in `loggingFailures` of the client, the server or the engine, and
no logger runs while a server holds its lock.

A record of a disabled level costs one level check and allocates nothing on every path that runs per call or per
connection; only a record of the transport that a server holds back while it binds or closes, such as a deleted stale
socket, allocates one entry, and only while its level is enabled. A server notes when it opened a connection, one small
object per connection, whatever the level is.

A logger must not send its records through an `IpcHttp` engine it logs for: the engine connects while it holds the slot
of the connection, so a logger that blocks holds the slot, and one that waits for the same engine can wait forever once
every slot is held.

## Building

```bash
./gradlew check
```

It needs JDK 25, CMake, Ninja and network access; the C++ library is compiled only on Windows, with MSVC and
clang-tidy. The rules for code, tests and the build are in [AGENTS.md](AGENTS.md), how a
change gets in is in [CONTRIBUTING.md](CONTRIBUTING.md), and how to report a vulnerability is in
[SECURITY.md](SECURITY.md).
