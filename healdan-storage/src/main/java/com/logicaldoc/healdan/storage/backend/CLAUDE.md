# healdan-storage/src/main/java/com/logicaldoc/healdan/storage/backend

The backends' code, and what `S3Backend` must leave behind at shutdown. `healdan-storage/CLAUDE.md` still applies.

- `S3Backend` leaves nothing of the AWS SDK's running or on a thread, which Tomcat's check for leaks would report at shutdown (smoke step 8): its reads ask for a stream with no first-byte timeout (`stream()`), as the SDK's timeout runs a timer thread of its own, so a new `getObject` passes `stream()` too; and its client's `SdkThreadState` interceptor clears the SDK's XML parser's `ThreadLocal`, found by name, as each call ends (`S3BackendTest#testTheSdkLeavesNothingBehind`, which fails where an SDK upgrade moves it; spec `docs/superpowers/specs/2026-12-04-shutdown-threads-design.md`).
