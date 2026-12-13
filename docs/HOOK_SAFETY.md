# Hook safety gate (optional root / LSPosed path)

The LSPosed Camera2 hook is OFF by default. A target app is hooked only if every check passes:

1. **Master switch** is on (Advanced screen, default OFF).
2. **Package denylist** (`HookDenylist`): banking, payment, government-ID and KYC package names and category tokens are refused.
3. **Per-app opt-in**: the user added this exact package.
4. **Embedded identity-verification SDK scan** (`KycSdkDetector`): the app's base and split APKs are scanned for the dex type descriptors of known KYC, liveness, ID-document and bank-linking SDKs (Onfido, Jumio, Veriff, Persona, Sumsub, Socure, Incode, FaceTec, iProov, Mitek, IDnow, Regula, AU10TIX, Shufti Pro, Trulioo, MetaMap, Yoti, BlinkID, Daon, Innovatrics, Stripe Identity, Plaid Link, Alloy, Entrust). A match refuses the app whatever its package name.

The scan runs twice:

- **When adding an app** on the Advanced screen, so the user sees the refusal and the vendor.
- **At hook time** inside the target process, before any hook is installed. This one is authoritative and **fail-closed**: if the APK can't be read, the app is refused. A refusal is remembered for that process, so the per-frame check refuses too.

The vendor list is not exhaustive. It errs toward refusing. VictorCam is for privacy testing, streaming demos and user-owned content only: not for fraud, KYC/biometric bypass or impersonation.
