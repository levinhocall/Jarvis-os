# Phase 1 exit gates

| Gate | Evidence needed |
|---|---|
| CI dependencies | Upstream archiver-utils and Actions glob dependencies that admit patched glob and minimatch versions. Re-run npm audit, clean install, helper tests and hosted report/cache jobs on that graph. |
| Android runtime | Review the API 36 runtime job and failures by test case. Verify startup, navigation, settings, permission transitions and encrypted data preservation. |
| Hardware and providers | Use a disposable account and consenting test device for microphone capture, wake reliability, accessibility enable/disable, and authenticated AI responses. Record device, OS and source revision without private audio or keys. |
| Distribution | Inspect the exact built APK, verify debug signer, package identity, digest and packaged contents before delivery. Record the source SHA and run. |
| Licenses | Map model-specific notices and unresolved asset provenance before a release with different distribution terms. |

PROJECT_STATUS.md and TEST_REPORT.md record which gates have evidence. Phase 2 work requires a separate decision.

## Phase 2 Android UI delivery gates

- Phase 1: repository cleanup and verified Android baseline on main 62b97d5.
- Phase 2: existing Android presentation, themes and setup, Home, Chat, Voice, Settings, accessible navigation and operational workspace polish. Source-based inventory and exact-SHA screenshots, CI and APK are delivery gates. No new engine permissions.
- Phase 3: advanced voice/orb engine, only when explicitly authorized. Phase 2 native rendering consumes existing runtime facts and does not extend capture or synthesis.
- Future separate phases: Dots runtime, authorized coding and GitHub integrations, floating assistance, and advanced Android automation. Do not expose a navigable mock as finished functionality. UI foundations are passive host components requiring an actual data and approval boundary.

## Planned workspace states

| Future surface | Host contract before activation | Phase 2 foundation |
|---|---|---|
| Dots | Persistent user-owned agent identity, capability, status, permission and explicit control events | Dot visual identity row using real status labels or none |
| Coding | Verified workspace context, authorized operation result, source revision and error details | Existing Dev Studio display and read-only artifact/status card |
| GitHub | Authorized account/repository selection and reliable loading, disconnected, unauthorized, rate limit and offline facts | Generic read-only repository/revision and status card; no fabricated repository, PR or run data |
| Floating assistant | Real overlay capability, explicit system approval and safe dismiss/control paths | No new overlay permission or independent service |

### Phase 3 verification handoff

Finish the voice renderer and commit source without a separate APK or physical test cycle. Retain automatic CI. Run the documented real-device and comprehensive verification matrix only at the final owner-directed release phase. No Phase 4 implementation is included.
