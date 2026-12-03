# Phase 1 exit gates

| Gate | Evidence needed |
|---|---|
| CI dependencies | Upstream archiver-utils and Actions glob dependencies that admit patched glob and minimatch versions. Re-run npm audit, clean install, helper tests and hosted report/cache jobs on that graph. |
| Android runtime | Review the API 36 runtime job and failures by test case. Verify startup, navigation, settings, permission transitions and encrypted data preservation. |
| Hardware and providers | Use a disposable account and consenting test device for microphone capture, wake reliability, accessibility enable/disable, and authenticated AI responses. Record device, OS and source revision without private audio or keys. |
| Distribution | Inspect the exact built APK, verify debug signer, package identity, digest and packaged contents before delivery. Record the source SHA and run. |
| Licenses | Map model-specific notices and unresolved asset provenance before a release with different distribution terms. |

PROJECT_STATUS.md and TEST_REPORT.md record which gates have evidence. Phase 2 work requires a separate decision.
