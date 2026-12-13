# Roadmap — VictorCam

Victorious Framework · 2026-12-12. One PR per item. Draft PRs only; no release without the owner's word.

| # | Item | Why | Done when |
|---|---|---|---|
| C1 | Refuse apps that embed identity-verification SDKs | Package-name matching misses KYC SDKs inside other apps (ARCHITECTURE §4.1). | At hook time `HookGate` also refuses a target whose class loader holds known KYC or liveness SDK packages (Onfido, Jumio, Veriff, Persona, Sumsub, Socure, Incode, FaceTec and similar), with tests, and the allow-list screen shows why an app was refused. |
| C2 | Device pass | No hardware verification. | Each source and the camera-intent handler checked on a phone, results recorded in `docs/`. |
| C3 | Root module flash test | Untested on Magisk, KernelSU, APatch. | Install, boot and uninstall recorded for each. |
| C4 | SRT via libsrt (optional) | Current SRT is TS over UDP. | Decide whether to vendor libsrt; if yes, caller and listener modes with tests. |
| C5 | First release | None published. | Signed release from CI, only when the owner asks. |
