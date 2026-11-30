# KaliDroid Ops consolidation record

Date: 2026-11-30

This branch is the non-destructive integration workspace for reconciling `110we/al` into the canonical candidate `110we/-`.

## Source heads
- Canonical candidate: `110we/-@18107c2c622dce14ebd4d43e7cca1569238291c9`
- Additional source: `110we/al@3e66aff7b778dd663eef85475d50cd9e37083788`

## Verified tree relationship
- `al`: 88 tracked files.
- `-`: 99 tracked files.
- Shared paths: 88.
- Identical blobs: 60.
- Different blobs: 28.
- Paths only in `al`: 0.
- Paths only in `-`: 11.

At these exact commit heads, `-` contains every path found in `al`, and adds 11 more. This makes `-` the provisional canonical base. The source repository `al` remains intact and is not deleted or overwritten.

## Review priorities
1. Android entry/init flow: `MainActivity.kt`, `PermissionChooserActivity.kt`, `KaliDroidApp.kt`.
2. Container/rootfs: `KaliContainer.kt`, `RootfsManager.kt`, `MountManager.kt`, downloader and archive extraction.
3. Permission execution: NORMAL / Shizuku ADB / ROOT behavior, explicit grants, downgrade paths, and audit logging.
4. Backend: WebSocket routing, native executor forwarding, REST contracts and command allowlists.
5. Frontend: React/Vue overlap, route entry points, dependencies and styling.
6. Build: Gradle plugin/dependencies, Android manifest, CI workflow.

## Safety findings to verify
- The v2.1 change notes state that a static `proot` binary must be supplied at `app/src/main/assets/proot`; the checked tree contains a placeholder markdown file, not evidence of the binary.
- `RootfsManager.extract()` currently deletes the existing rootfs before extraction/verification of the replacement has succeeded. This should be changed to stage, validate, then atomically replace.
- The archive extractor must be reviewed for path traversal, symlink/hardlink handling, size limits and cleanup behavior before treating rootfs import as safe.
- The backend command allowlist and WebSocket authentication must be reviewed before exposing the service on an untrusted network.
- No build or runtime tests have been run by this audit.

## Integration rule
Do not blindly overwrite the 28 differing paths. Review each diff and retain the stronger implementation while preserving unique functionality and the original source commit provenance.

## First code change in this branch

File: `app/src/main/java/com/kalidroid/kali/RootfsManager.kt`

The previous implementation deleted the installed `kali-rootfs` directory before attempting extraction. A damaged archive or failed extraction could therefore destroy the existing installation.

The integration branch now:
1. extracts into a temporary directory under app-private `filesDir`;
2. checks for `etc/os-release` before replacement;
3. renames the old rootfs to a temporary backup;
4. activates the staged candidate;
5. attempts to restore the old rootfs if activation fails.

This is a source-level safety improvement only. It has **not** yet been compiled or exercised on Android. Tar parsing hardening, archive limits, network download validation, and rollback tests remain open.
