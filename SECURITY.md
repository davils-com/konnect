# Security Policy

## Supported Versions

Security fixes are released for the latest minor version of the current major release.

| Version | Supported |
|---------|-----------|
| 2.3.x   | Yes       |
| < 2.3   | No        |

## Reporting a Vulnerability

**Do not open a public issue for a security problem.**

Report it privately through GitHub's
[private vulnerability reporting](https://github.com/davils-com/konnect/security/advisories/new),
or by email to development@davils.com.

Please include:

- the affected Konnect version, module and JDK,
- a description of the impact — what an attacker gains,
- the steps to reproduce it, ideally as a minimal Kotlin snippet or test,
- any mitigation you are already aware of.

We acknowledge a report within three working days and agree on a disclosure date with you.

## Scope

Konnect is a library: it runs with the privileges of the application that uses it. It treats everything it reads
from outside the program as untrusted: address, netmask, network, interface, range and port texts, prefix lengths
and the octets and groups handed to a factory, and in the IPC modules every byte, name and identity of a peer and every
file that lies at the path of a socket.

The following are **in scope**:

- input that makes Konnect use unbounded memory or CPU, overflow, or crash with an unexpected exception,
- untrusted text that reaches a message, a report or a `toString`, so it can forge log lines or control a terminal,
- a parser that accepts what it documents as refused, such as an IPv4 octet with a leading zero, which other
  software reads as octal, or a network with host bits set,
- a classification that is wrong in a way that weakens a check, such as a private, loopback or link-local address
  that `AddressCategory` reports as public,
- arithmetic that overflows or wraps, such as the count of a range, the next network or a port range,
- a peer that passes for another user, or that reaches a server or a client whose `IpcAccess` does not permit it,
- text that breaks out of its place in an HTTP message, or a response that the peer assigns to the wrong request,
- a peer that holds a connection, a buffer or a thread longer than the documented limits allow,
- a bind or a close that changes or deletes something that is not the socket of the server,
- a log record of the IPC modules that carries text of a peer or the system, such as the user of a peer or the
  reason of a refusal, in its message instead of a field, that carries such a text longer than
  `Limits.MAX_LOGGED_TEXT_LENGTH`, that carries the message or the stack of a failure although `FailureLogging.Full`
  did not ask for it, or that is written for every request, read or write, or for every repeated refusal instead of
  its first, second, fourth and every further power-of-two occurrence,
- a logger that throws an `Exception`, a cancellation included, and so changes what a client, a server or an HTTP
  engine over IPC does, a logger that runs while the lifecycle lock of a server is held, and a close or a stop that
  depends on the logger to release a socket, a pipe or a connection.

The following are **not** vulnerabilities in Konnect:

- a vulnerability in the JDK, the Kotlin standard library, `kotlinx.coroutines` or Kore — report those to the
  respective project,
- an application that trusts an address it read from a header of a request it did not authenticate,
- the resolution of host names; Konnect never resolves a name or opens a network connection,
- `konnect-testing` on a production class path; its values are fixed by design,
- what a kheck logger of the application does with a record, such as where it writes it and which secrets it masks;
  with `FailureLogging.Full` the messages and stacks of failures reach it as the application asked,
- a `VirtualMachineError` or an `InterruptedException` that a logger throws and that reaches the caller, and a logger
  that blocks the thread that writes: as everywhere Kore's `isolated` contains foreign code, these are not contained.

## Known Limitations

- `AddressCategory` follows the IANA special-purpose registries at the time of a release. A newer registry entry
  needs a newer release of Konnect.
- Konnect reads only the canonical forms it documents. IPv6 zone identifiers, such as `fe80::1%eth0`, and the
  shorthand IPv4 forms of `inet_aton`, such as `127.1`, are refused.
- On Windows a server reads the user of a client from the process that opened the pipe. Only the users its `IpcAccess`
  permits can open the pipe at all; which of several permitted users it was relies on the process still running when the
  server reads it. A client compares the user of a server with the owner of the pipe as well.
- `IpcHttpServer` has no limit of connections per user. Every user `IpcAccess` permits can take all of
  `maxConnections` for as long as it keeps them busy within the timeouts.

## Verifying a Release

Releases are published to `https://repo.davils.com/releases` and signed with the release key of Davils. Its fingerprint
is

```text
36F578E8AD2D4391E0FA6C18154C625FAD370063
```

A consumer can pin it as a `trusted-key` for the group `com.davils` in its own
`gradle/verification-metadata.xml`. A release also carries a signed build provenance attestation made by the GitHub
Actions run that built it:

```bash
gh attestation verify konnect-core-jvm-2.3.0.jar --repo davils-com/konnect --signer-repo davils-com/kotlin-workflow
```

Snapshots in `https://repo.davils.com/snapshots` are neither signed nor attested and are not meant for production.
