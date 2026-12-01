# Security policy

- Never commit API keys, signing keys, passwords, or private user documents.
- API keys are stored using Android EncryptedSharedPreferences and are sent only to the provider selected by the user.
- Use HTTPS endpoints only for AI providers; do not disable certificate validation.
- Report security issues privately to the repository owner rather than opening a public issue with exploit details.
- Before a public production release, review dependency updates, backup/export behavior, log redaction, and data-retention controls.
