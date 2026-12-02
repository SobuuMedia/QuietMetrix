# QuietMetrix SDK 0.8.4

This release updates the SDK for the experiment workspace and named variants.

- Prevents concurrent Linux and Windows state writes from sharing a temporary file.
- Adds `resolveNamedExperiment`, `observeNamedExperiment`, and explicit rendered-exposure
  tracking for two to five named variants through the schema-3 configuration endpoint.
- Adds Compose `NamedExperimentVariants`, with a safe fallback while configuration is pending,
  unavailable, or the installation is not eligible.
- Preserves stable variant IDs independently of friendly display labels. Configuration,
  allocation revision, and enrollment remain pinned for the SDK session; a new allocation
  takes effect on the next app launch.
- Tracks configured goals against the named variant originally exposed, preserving attribution
  when older sessions report after the dashboard changes allocation.
- Retains existing v2 A/B APIs and assignments. Revised runs and additional variants require
  the named API; upgrading the dependency does not rewrite application experiment placements.

Core, Compose and debug modules, generated npm metadata, and the runtime SDK version use
`0.8.4`. Use a Kotlin 2.4.21-compatible consumer toolchain.

## Local installation

From the QuietMetrix repository on macOS:

```sh
python3 tools/release/prepare-sdk.py --check
python3 tools/release/prepare-sdk.py --local
```

This installs host-supported Maven publications under `io.github.sobuumedia` in Maven Local.
Consumers must declare `mavenLocal()` ahead of remote repositories and request version
`0.8.4` for `quietmetrix-sdk`, `quietmetrix-sdk-compose`, and optional `quietmetrix-sdk-debug`.

Sobuu's local version catalog is pinned to `0.8.4`. Restart the app to fetch the updated
configuration; the server must include the experiment lifecycle/schema-3 changes. To roll
back local testing, restore Sobuu's prior version pin; 0.8.3 artifacts remain installed.
