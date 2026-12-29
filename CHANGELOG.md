# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## 2.3.0 - 2026-12-29

### Added

- **A closed connection and a full server are in the log.** An `IpcServer` writes every closed connection with its peer
  and the time it was open, `konnect.ipc.duration`, at the level Debug, and an accept that waits because all
  `maxConnections` connections are open, with `konnect.ipc.limit`, at the level Warn. The wait is written at its first,
  second, fourth and every further power-of-two occurrence, so a peer that keeps the server full cannot flood the log.
  The close is written after the connection has given its slot back
  ([#2](https://github.com/davils-com/konnect/issues/2)).

### Changed

- **Konnect builds on Kore 3.5.0, konfetti 2.1.2, kollect 3.1.0, knot 4.0.1, katalog 2.0.2, kontinuity 3.1.0,
  Kreate 5.12.2 and the pipeline of kotlin-workflow 2.2.0.** The JVM variants of every module now declare
  `org.gradle.jvm.version` 25, so Gradle refuses Konnect on an older JDK when it resolves the dependencies and not at
  run time.
- On Kotlin/Native, Linux and macOS run the Unix sockets of `konnect-ipc-core` through the same code. How a peer is
  checked, a path is bound and a socket is closed is unchanged
  ([#3](https://github.com/davils-com/konnect/issues/3)).

### Fixed

- **`konnect-bom` manages the `-jvm` artifact of every module**, such as `com.davils:konnect-ipc-server-jvm`, so a Maven
  build that imports it needs no version of its own for them.
- **A disabled log level allocates nothing when a server binds or closes.** An `IpcServer` holds its records back while
  it binds or closes and made one small object to look for them, also when there were none and the level was disabled.

## 2.2.0 - 2026-12-28

### Added

- **A write timeout for responses.** `IpcHttpServerConfig.responseWriteTimeout`, 30 seconds unless it is set, is how long
  a peer may take to accept the next part of a response, at most 64 KiB. A peer that sent a request and never read the
  answer held its connection for as long as it liked, and enough of them kept every other peer out. Its connection is now
  closed, counted in `konnect.ipc.http_server.failures` with the reason `write_timeout` and logged at the level Info,
  bounded like every repeated record. A connection that switched its protocol has no such limit.
  `Limits.DEFAULT_RESPONSE_WRITE_TIMEOUT_MILLIS` and `IpcHttpServerViolationCodes.INVALID_RESPONSE_WRITE_TIMEOUT` are new.
- `FileKindApi`, which `UnixSocketApi` now extends, `FileKind`, `Handover` and `PipeIdentityApi.pipeOwnerSid`, all
  `@DavilsInternal`. A binding written before them inherits implementations that fail, so it refuses to bind instead of
  deleting something, and takes a server for unknown. `FakeUnixSocketApi.place` and `FakeNamedPipeApi.pipeOwner` set what they answer.

### Changed

- **`IpcHttpServer` keeps accepting after failures.** It gave up after 16 failed accepts in a row, so a process that ran
  out of file descriptors for a moment stayed unreachable until it was restarted. It now tries again for as long as it
  runs, with a pause that doubles from 10 milliseconds to one second, and reports Down while more than three accepts in
  a row failed. The record at the level Error is replaced by one at the level Warn, bounded by occurrences.
- **`IpcHttpServer` checks `Host`.** A request of HTTP/1.1 without `Host`, any request with more than one, and a `Host`
  that is not a host with an optional port from 0 to 65535 are answered with 400, as RFC 9112 asks for. HTTP/1.0 may
  leave it out. `call.request.origin` no longer takes a malformed port for the default one.
- **The user of the process comes from the system.** On the JVM the current user was the system property `user.name`,
  which is `?` for a user without an entry in the user database, as in many containers, and can be set on the command
  line. It now comes from the effective user id on Linux and from the process elsewhere, so a server and a client under
  such a user reach each other, and `user.name` no longer decides who is trusted.

### Fixed

- **A response never has another length than it announced.** `IpcHttpServer` sent the body of an application as it was,
  even when it was longer or shorter than its `Content-Length`, and sent two lengths that contradicted each other, so
  the peer took a part of one response for the start of the next. No byte beyond the length is sent now, a body that
  is too short or too long closes the connection, and a length that is malformed, ambiguous or not the one of a body
  that is known is answered with 500. The application gets the failure, and it is counted with the reason
  `response_length`.
- **A client on Windows compares the owner of the pipe with the user of the server.** The user came from the process id
  of the server alone, which Windows gives to another process once the first one ended. A server whose pipe belongs to
  another user than its process, except the administrators and the system, is now a server without a known user, which
  the default access refuses.
- **A managed directory that is a symbolic link is refused.** The directory of a named address was checked and
  restricted through a link, so the permissions of another directory of the same user could be changed. Such a bind now
  answers `IpcBindResult.AccessDenied`.
- **A bind deletes nothing but a socket.** A file, a directory, a link or a pipe at the path of the socket was taken for
  a socket left behind and deleted. It now stays, and the bind answers `IpcBindResult.Unavailable` with the reason.
- **Accepts at the same time do not disturb each other.** Cancelling one of several `accept()` calls could wake another
  one instead, and never ended. They now wait for their turn. A client that arrives for a cancelled accept is handed to
  the next one instead of being lost, on Windows as well.
- **A cancelled connect or bind leaves nothing open.** A connect that was cancelled or timed out at the moment it
  succeeded left its socket or pipe open, and a cancelled bind left a server that nobody could close. Both are released.
- **A connection that fails never passes for the end of a body.** `IpcHttp` read a response without a
  `Content-Length` and without chunks until the connection closed, and took a connection that failed before or between
  two copies of the body for one the server had closed. The caller got an empty or a cut off body as a complete one.
  Reading such a body now fails with the failure of the connection; a server that closes the connection still ends it.
- **`IpcHttp` names the port in `Host`.** The header held only the host of the address. It now holds the port as well
  when it is not the one of the scheme, as RFC 9112 asks for.
- **`IpcHttp` sends the `Host` header of the caller.** It was dropped without a word. A single one now replaces the host
  of the address, and more than one is refused with an `IllegalArgumentException`. A caller that passes on headers from
  an untrusted source and relied on the engine to drop `Host` has to remove it now, and one that wrote the port into
  the host of the address to get it into the header has to stop doing so.
- **A host with a line break is refused.** A line break in the host of an address reached the head of the request as it
  was and could add headers to it. It now fails with an `IllegalArgumentException` before anything is sent, like a line
  break in a header.
- **A request line cannot be broken up.** The method and the address of a request reached its first line as they were.
  Ktor encodes the path of an address, but not its query, so `get("http://name/?q=$text")` with a line break in `text`
  could add headers or a second request; an encoded path, an encoded parameter and a method of the caller could as
  well. A space or a control character in the method or the encoded address now fails with an
  `IllegalArgumentException` before anything is sent. This includes an unencoded space in a query, which never made a
  valid request line; `url.parameters` encodes it.
- **An address without a path asks for the root.** `IpcHttp` sent `http://name` with an empty target, which is no valid
  request, and lost the query of `http://name?q=1` or took a part of it for the path. It now asks for `/` and keeps
  the query.
- **`IpcHttpServer` reads an IPv6 host without a port.** `call.request.origin.serverHost` cut `[::1]` to `[:`, because
  the last colon of the address was taken for the one before the port. It now holds the whole address.

## 2.1.0 - 2026-12-21

### Fixed

- **A server on a Unix domain socket never replaces a live server.** Two ways let a second `bind()` take the path of a
  server that still listened, which then reached no client and reported nothing:
  - Two servers that bound the same address at the same moment both saw the path free, and the later move of its
    staged socket replaced the socket of the other, so both answered `IpcBindResult.Bound`. The staged socket now
    reaches its path through a hard link, which the file system refuses when the name is taken, so the later server
    gets `IpcBindResult.AddressInUse`.
  - A live server whose backlog was full refuses a connect on macOS just like a socket left behind, so a second
    server took it for gone, deleted it and bound in its place. A server now holds an exclusive lock on the file
    `<socket>.lock` next to its socket while it listens, which the operating system releases when the process ends,
    and a socket is only replaced when nobody answers it and nobody holds its lock. The lock file is created with
    the permissions `rw-------`, never through a symbolic link, is refused when it belongs to another user and stays
    on disk after the server is closed. Kotlin/Native uses locks of the open file description, which a second open in
    the same process cannot release; the JDK offers only locks of the process, so the JVM asks for the lock only after
    the socket did not answer.

  This closes squatting and denial of service against the users of a name, such as a single instance election or
  kortex. `UnixSocketApi.move` no longer replaces an existing target and throws `AddressInUseException` instead, and
  `UnixSocketApi.lock` is new; both are `@DavilsInternal`, and `FakeUnixSocketApi` follows them and shows the locks it
  holds in `locked`.

## 2.0.0 - 2026-12-14

### Added

- **Kotlin/Native.** Every module is built for `linuxX64`, `macosArm64` and `mingwX64` as well, besides the JVM and,
  outside the IPC modules, `wasmJs`.
- **Local connections on Kotlin/Native.** On Linux and macOS a server and a client meet on a Unix domain socket through
  `platform.posix`, with every descriptor closed on exec, the user of a peer read from `SO_PEERCRED` on Linux and
  `getpeereid` on macOS, an accept that a self-pipe wakes when the server closes, and the same private staging
  directory, permissions and atomic move as on the JVM. On Windows the named pipes are written in Kotlin against
  `platform.windows` with the same calls, flags and security descriptors as the C++ library of the JVM: a protected
  DACL, remote clients rejected, the first instance created as the first instance, overlapped reads, writes and
  connects that a cancel ends, and clients that open a pipe for identification only. The temporary directory is the
  one the JDK uses, so a JVM and a native process find the same sockets.
- **The IPC modules log to a `Logger` of kore-kheck.** `ipcTelemetry { logging { logger = ...; failures = ... } }`
  sets an `IpcLogging` with a `com.davils.kore.kheck.Logger`, the logging API of Kore that a kheck engine implements,
  and `FailureLogging.Type` or `FailureLogging.Full`; it defaults to `IpcLogging.None`, which writes nothing.
  `konnect-ipc-core` depends on `com.davils:kore-kheck` through `api`. Every
  `IpcServer`, `IpcClient`, `IpcHttpServerEngine` and `IpcHttpEngine` makes one child logger and writes its lifecycle,
  its refusals and its failures, never a request, a read or a write:
  - `server`: the server listens, was closed or deleted a stale socket (Info); a bind was refused or a part of the
    socket could not be released (Warn); a peer was refused (Warn, bounded); a peer was accepted (Trace).
  - `http` of the engine: it started and stopped (Info); it rejected requests it could not serve, a body that did not
    arrive in time included (Info, bounded); its bind failed or its accept loop gave up (Error); it cancelled calls
    after the grace period (Warn); it lost a connection to its transport (Debug, bounded).
  - `client`: a connect succeeded (Debug) or failed (Debug, bounded); the client left a server it does not trust
    (Warn, bounded).
  - `http` of the client engine, when its connector is an `IpcClient`: a connect failed (Warn, bounded); the engine
    was closed, with the number of idle connections it closed (Debug).
  - `client.retry`: the connect retry of a client passes the IPC logging to its kontinuity environment, so the records
    of the retry, such as a failed interval function, land under the child `client` with the same failure logging;
    without a logger the retry logs nothing.

  A bounded record is written at its first, second, fourth and every further power-of-two occurrence since its
  instance was created, with the count. Text of a peer or the system appears only as a field value, cut to
  `Limits.MAX_LOGGED_TEXT_LENGTH`. A logger that throws, a cancellation included, changes nothing and is counted in
  the new `loggingFailures` of the client, the server and both engines; a `VirtualMachineError` or an
  `InterruptedException` of a logger passes on, but closes the connection the server or the client would have handed
  out first. No logger runs while a server holds its lifecycle lock, and a close or a stop does its work before it
  writes. A disabled level costs one level check and allocates nothing on the paths that run per call or per
  connection.

### Changed

- **Built with Kotlin 2.5.0 on Kore 3.4.1, konfetti 2.1.1, kollect 3.0.0, knot 4.0.0, kontinuity 3.0.0 and katalog
  2.0.0**, which log through kore-kheck as well, and on Ktor 3.6.2, kotlinx-coroutines 1.11.0, kotlinx-io 0.9.3 and
  atomicfu 0.33.0. Konnect is compiled with language version 2.5 and API version 2.4, so it needs Kotlin 2.4 or newer;
  it is built with Kreate 5.10.1 and Gradle 9.9.4, the pipeline runs kotlin-workflow 2.0.3, and the Wasm tests run on
  Node.js 24.22.1, the default of Kotlin 2.5.0. Kore 3.0.0 removed `contained`; the IPC modules contain foreign code
  with `isolated` where it does not suspend and with `attempted` where it does.
- **Konnect takes part in local development with Kreate 5.10.1.** A build of Kore, konfetti, kollect, knot, kontinuity
  or katalog installed with `kreateLocalPublish` on the same machine replaces the release; the pipeline runs
  kotlin-workflow 2.0.3, which removes the trust rule for local builds before every CI build.
- **The IPC modules are Kotlin Multiplatform libraries for the JVM and Kotlin/Native (breaking).**
  `konnect-ipc-core`, `konnect-ipc-client` and `konnect-ipc-server` publish `jvm`, `linuxx64`, `macosarm64` and
  `mingwx64` variants; Gradle and Maven pick the JVM variant as before. There is no Wasm variant: a browser has no
  sockets and Node.js cannot read the user of a peer, which Konnect refuses to do without.
- **A Unix socket address is a `FilePath` of katalog-files (breaking).** `IpcAddress.UnixSocket(path)` and
  `IpcAddress.UnixSocket.isValid(path)` take a `com.davils.katalog.files.FilePath` instead of a `java.nio.file.Path`,
  so the same address works on every target; `konnect-ipc-core` depends on `com.davils:katalog-files` through `api`.
  To migrate on the JVM, convert with `toFilePath()` of katalog-files, or parse the text with
  `FilePath.parse(text, PathStyle.Posix)`.
- **The platform seams of the IPC modules changed (breaking for code that opts into `@DavilsInternal`).**
  `IpcEnvironment.temporaryDirectory` is a `FilePath`; `UnixSocketApi` takes `FilePath`s and
  `com.davils.katalog.files.Permissions`; `UnixSocket` reads into and writes from a `ByteArray` range instead of a
  `ByteBuffer` and throws the new `SocketClosedException`, `AddressInUseException`, `ConnectionRefusedException` and
  `SystemCallException`, all `kotlinx.io.IOException`s; `NamedPipeApi` reads and writes `ByteArray` ranges and writes
  the security identifier of a process into a `CharArray`; `NativeResult`, `blocking` and the new `interruptible`
  live in `com.davils.konnect.ipc.core.transport` until Kore offers them on Kotlin/Native
  ([davils-com/kore#7](https://github.com/davils-com/kore/issues/7)). `IpcPlatform.unixSockets` is `null` where the
  platform has none, `IpcPlatform.namedPipes` is a `NamedPipeApi?` instead of a `NativeLibrary`, and
  `IpcPlatform.currentProcessId` is a `Long?` from knot-platform. The running system comes from `Host.current` of
  knot-platform instead of `HostPlatform` of Kore.
- **The IPC fakes of `konnect-testing` run on the JVM and on Kotlin/Native (breaking).** `FakeNamedPipeApi` takes
  `isBlocking` instead of a `CountDownLatch`, `FakeUnixSocketApi` records `FilePath`s and `Permissions`, and
  `FakeIpcEnvironment` takes a `FilePath` as its temporary directory.
- **`IpcTelemetryBuilder` is a `ValidatingBuilder` and `IpcTelemetry` is `Validatable`.** Once a builder was built or
  validated, every change throws an `IllegalStateException`, and a second `logging { }` block is reported as a
  duplicate. `IpcTelemetry.toString` also tells whether a logger is set.

### Removed

- **`konnect-ipc-shutdown` is gone; its shutdown tasks live in `konnect-ipc-server`.** `ShutdownPlanBuilder.ipcServer`
  and `ShutdownPlanBuilder.ipcHttpServer` keep their names, parameters and behaviour and move from the package
  `com.davils.konnect.ipc.shutdown` to `com.davils.konnect.ipc.server`. `konnect-ipc-server` depends on `knot-shutdown`
  through `api`, and `konnect-bom` no longer names the removed module. To migrate, replace the dependency on
  `com.davils:konnect-ipc-shutdown` with `com.davils:konnect-ipc-server` and the imports
  `com.davils.konnect.ipc.shutdown.ipcServer` and `com.davils.konnect.ipc.shutdown.ipcHttpServer` with
  `com.davils.konnect.ipc.server.ipcServer` and `com.davils.konnect.ipc.server.ipcHttpServer`.

### Fixed

- **The HTTP client over IPC reuses its connection for the next request at once.** A connection went back to the pool
  only after the body of its response had ended, so a request sent right after reading that body could find no idle
  connection and open a second one, more often on a loaded machine. The connection is now back in the pool before the
  end of the body is visible.
- **A stopped HTTP engine over IPC always ends.** A stop that was cancelled while it waited for the calls in flight,
  as the drain task of a shutdown was once its time was up, skipped the end of the engine, so its server job kept
  running and `start(wait = true)` never returned. The engine now ends in every case, and `ipcHttpServer` of a
  shutdown keeps a tenth of a second of its task for that end, so a call that does not end no longer makes the task
  time out.
- **An HTTP engine over IPC whose acceptor dies reports itself down.** A failure of the platform, such as an
  `OutOfMemoryError`, that ended the loop accepting connections left the engine healthy although it no longer
  accepted; its health is now down.
- **A foreign cancellation no longer ends the calling coroutine.** A `CancellationException` that the response parser
  of Ktor throws in the HTTP client over IPC, or the request parser or the decoder of the query in the HTTP engine over
  IPC, did not come from the cancellation of the caller, yet it was thrown on and ended the coroutine of the exchange,
  the connection or the call silently. The client now refuses such a head as malformed, and the engine answers such a
  request head or query as a bad request.

## 1.2.1 - 2026-12-03

### Changed

- **Built with Kreate 5.6.3 and Gradle 9.9.3 on Kore 2.5.2, konfetti 1.1.3, kollect 1.1.2, kontinuity 1.2.1 and Ktor
  3.6.2.** `konnect-ipc-shutdown` now builds on Knot 2.0.0; its `knot-shutdown` is unchanged, so an application that
  binds a server to the shutdown of Knot moves to Knot 2.0.0 with it.
- **Clean inspections.** The code and the tests of every module pass the inspections of IntelliJ without a warning;
  the behaviour of Konnect is unchanged.

## 1.2.0 - 2026-11-27

### Added

- **A server that drains.** `IpcServer.awaitIdle()` waits, through the `AdmissionGate` of Kore, until the server is
  closed and every connection it handed out is closed again; no connection is handed out once `close` returned.

### Changed

- **A client retries a connect by default.** `IpcClientBuilder.connectRetry` starts as `DEFAULT_CONNECT_RETRY`, three
  attempts with an exponential backoff from 100 milliseconds to 1 second and a proportional jitter, so a client that
  starts with its server waits for it to listen. A server that is not trusted or refuses access is still never tried
  again, and `connectRetry = null` makes a client try once, as 1.1.0 did by default.
- **`ipcServer(server)` of `konnect-ipc-shutdown` waits for the open connections.** After closing the server, the task
  waits through `awaitIdle` until the connections it handed out are closed; a connection that outlives the timeout of
  the task is reported as a timed out task and stays with its owner.

## 1.1.0 - 2026-11-26

### Added

- **`konnect-ipc-shutdown`, the binding to the coordinated shutdown of Knot.** `ipcServer(server)` closes an IPC server
  in the stop phase and `ipcHttpServer(engine, gracePeriod)` drains an HTTP engine over IPC in the drain phase, both
  within the time the shutdown has left.
- **A connect retry for clients that wait for a local server.** `connectRetry { maxAttempts = 5 }` retries a connect
  that finds no server, is not accepted in time or finds the server unavailable through the retry of kontinuity, with
  its backoff, jitter, budget, events and meters; a server that is not trusted or refuses access is never tried again.
- **Converters of Kore for ports, addresses and networks.** `PortConverters.port`, `PortConverters.portRange`,
  `AddressConverters.ipAddress` and `AddressConverters.ipNetwork` read them typed in the parameters of Kore, the
  environment of Knot and the properties of Kontext, refusing everything else with constant text.

### Changed

- **The events of the IPC client and server reach the bus through the `Emitter` of konfetti 1.1.0.**
- **The token of a staged socket and the environment of the IPC transports come from Kore 2.5.0**, `SecureEntropy` and
  `processVariable`, instead of an own `SecureRandom` and `System.getenv`.
- **Built with Kreate 5.5.2 and Gradle 9.9.2 on Kore 2.5.0, konfetti 1.1.0, kollect 1.1.0, kontinuity 1.1.0 and Knot
  1.2.0**, with Ktor 3.6.1, kotlinx-io 0.9.3 and the version floors of the build tools raised.

## 1.0.0 - 2026-11-25

The first version of Konnect: the network library of Davils as an open source library under the Apache License 2.0. It
reads and computes ports, IPv4 and IPv6 addresses, netmasks, networks, interfaces and ranges strictly, for Kotlin on the
JVM and on `wasmJs`, and connects processes on one machine over Unix domain sockets and Windows named pipes on the JVM,
with a Ktor client engine and a Ktor server engine that speak HTTP/1.1 over these connections. It is built with Kreate
5.5.2 on Kore 2.3.2, Kollect 1.0.0 and Konfetti 1.0.0 and published to `https://repo.davils.com`, the native library of
the named pipes per platform for Windows on x64 and ARM64. The code comes from the network and IPC libraries of an
internal Davils project and is hardened for critical infrastructure on the way.

### Added

- **The build of Konnect.** Kotlin Multiplatform modules for `jvm` and `wasmJs`, `konnect-core`,
  `konnect-internet-protocol` and `konnect-testing`, the JVM modules `konnect-ipc-core`, `konnect-ipc-client` and
  `konnect-ipc-server` under `konnect-ipc/`, and the BOM `konnect-bom`, built, checked and published like Kore on
  Kore 2.3.2 and Kreate 5.5.2.
- **Ports.** `konnect-core` holds `Port`, a value class over a number from `0` to `65535` with its `PortCategory`
  of RFC 6335, and `PortRange`, a range of ports that merges, iterates and is built in the `portRange { }` DSL.
  Both are read from text with `parse`, `parseOrNull`, `toPort` and `toPortRange`, which never quote the text they
  refuse, and inside a validation of Kore with `port` and `portRange`, which report the codes of
  `PortViolationCodes`. `Limits.MAX_TEXT_LENGTH` bounds every text Konnect reads; each module keeps its own
  tighter bounds in a `Limits` object of its root package.
- **The internet protocol.** `konnect-internet-protocol` holds IPv4 and IPv6 addresses with their
  `AddressCategory` from the IANA special-purpose registries as of 2025-10-09, netmasks, networks and interfaces in CIDR notation,
  ranges of addresses, subnetting, supernetting and the aggregation of networks, ported from the network library of
  Kide onto the validation of Kore. Every value is read with `parse`, `parseOrNull` and the `String` extensions,
  which never quote the text they refuse, and inside a validation with the extensions of `IpValidations`, which
  report the codes of `IpViolationCodes`. Networks, interfaces and ranges are also built in DSLs.
- **Tunnel addresses are never public.** Teredo `2001::/32` and 6to4 `2002::/16` have the new category
  `AddressCategory.Tunnel` and are not globally reachable, because they carry an IPv4 address that may be private
  or a loopback address; Kide counted 6to4 as public. The AS112, AMT, 6a44, service continuity, dummy and NAT64
  discovery blocks that Kide lacked have their categories as well.
- **Exact address counts.** `AddressCount` holds the number of addresses of a range or a network exactly, up to the
  `2^128` addresses of the whole IPv6 space, on the JVM and on Wasm; `toBigInteger()` turns it into a
  `java.math.BigInteger` on the JVM.
- **Local connections between processes.** `konnect-ipc-core`, `konnect-ipc-client` and `konnect-ipc-server` port
  the IPC of Kide onto Kore, Kollect and Konfetti, with HTTP inside client and server instead of modules of its own:
  addresses, access and peer checks over Unix domain sockets and Windows named pipes, length-prefixed framing,
  `ipcClient { }` and `ipcServer { }`, the Ktor client engine `IpcHttp` and the Ktor server engine `IpcHttpServer`.
  Spans, meters and events replace every log line of Kide; nothing is logged.
- **Hardened beyond Kide.** A Unix socket is bound in a private staging directory and moved into place, so it never
  exists with default rights; no error, reason or HTTP answer quotes what a peer sent; response and request heads,
  bodies, chunk lines, pipelined requests, idle and body timeouts and connections are bounded by the `Limits` of each
  module; the native library checks every buffer and argument and never throws across JNI, and includes the header
  Kreate generates, which Kide named wrongly; a failed traced block ends its span as an error, not as cancelled.
- **Native named pipes.** The C++ library of `konnect-ipc-core` is built with Kreate's JNI support and published per
  platform as `konnect-ipc-core-windows-x86_64` and `konnect-ipc-core-windows-aarch64`. It is built with MSVC only,
  which the build enforces, with every warning as an error, clang-tidy, control flow guard and Spectre mitigation, CET
  shadow stacks on x64 and signed return addresses on ARM64.
- **Test values.** `konnect-testing` holds `TestAddresses` and `TestNetworks` from the documentation ranges of RFC
  5737 and RFC 3849 and `TestPorts` from the dynamic range of RFC 6335. On the JVM it adds `TestIpc` with in-memory IPC connections,
  `ScriptedConnector` and the fakes of the IPC transports.
